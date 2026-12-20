# 多源账单管理与个人财务分析系统 —— 部署文档

> 本文档说明如何通过 Docker 将整套系统（前端 + 后端 + MySQL + Nginx 负载均衡）在一台干净机器上**一键部署**。

---

## 一、部署架构总览

```
用户浏览器
    │  访问 http://localhost:80
    ▼
┌─────────────────────────────────────┐
│  Nginx（统一入口 + 负载均衡器）          │
│  ├── 静态文件：前端 dist (index.html)   │
│  └── 反向代理 /api → 后端集群           │
└───────────────┬─────────────────────┘
                │  upstream 轮询
      ┌─────────┴─────────┐
      ▼                   ▼
 backend_1 (8080)    backend_2 (8080)   ← 两个后端实例
      │                   │
      └─────────┬─────────┘
                ▼
          MySQL (3306)                    ← 数据库容器
```

**核心设计**：
- Nginx 身兼两职：既托管前端静态资源，又作为反向代理将 `/api` 请求**轮询分发**给两个后端实例。
- 两个后端实例共享同一个 MySQL 数据库，实现**负载均衡 + 高可用**（单实例故障不影响服务）。
- 所有服务通过 `docker-compose` 一键编排启动。

---

## 二、目录结构

```
docker/
├── backend/
│   ├── Dockerfile                          # 后端镜像（JDK21 + fat jar）
│   └── finance-web-0.0.1-SNAPSHOT.jar      # 后端可执行 jar
├── frontend/
│   └── dist/                               # 前端构建产物（npm run build 生成）
├── nginx/
│   └── nginx.conf                          # Nginx 配置（含 upstream 负载均衡）
├── mysql/
│   ├── init.sql                            # 数据库初始化脚本（建表 + 种子数据）
│   └── clear-bills.sql                     # 账单数据清空脚本（换密钥时用）
├── docker-compose.yml                      # 一键编排所有服务
├── uploads/                                # 上传文件挂卷目录（账单截图/文件，容器重建不丢失，已 gitignore）
├── .env                                    # 私有环境变量（密钥/口令，已 gitignore）
├── .env.example                            # 环境变量模板（可提交）
└── DEPLOY.md                               # 本文档
```

---

## 三、前置环境要求

| 依赖 | 版本 | 说明 |
|---|---|---|
| Docker Desktop | 4.x+ | 需启用 WSL 2 后端 |
| Docker Compose | v2.x | 随 Docker Desktop 自带 |

> **国内网络注意**：需为 Docker 配置镜像加速器（Docker Desktop → Settings → Docker Engine → 添加 `registry-mirrors`），否则无法拉取 `mysql`、`nginx`、`eclipse-temurin` 等基础镜像。

---

## 四、部署步骤

### 步骤 1：打包后端 jar

在项目根目录（`match/`）执行：

```bash
mvn -f finance-bill-backend/pom.xml clean package -DskipTests
```

产物路径：`finance-web/target/finance-web-0.0.1-SNAPSHOT.jar`

将 jar 复制到 `docker/backend/` 目录：

```bash
cp finance-web/target/finance-web-0.0.1-SNAPSHOT.jar docker/backend/
```

### 步骤 2：打包前端

在前端项目目录执行：

```bash
npm run build
```

产物路径：`dist/`，将整个 `dist/` 目录复制到 `docker/frontend/` 下：

```bash
cp -r dist docker/frontend/dist
```

### 步骤 3：准备数据库初始化脚本

`docker/mysql/init.sql` 需包含完整的建表语句与种子数据。可通过 mysqldump 从现有库导出：

```bash
mysqldump -uroot -p<密码> --default-character-set=utf8mb4 --single-transaction --add-drop-table --databases match > docker/mysql/init.sql
```

> **注意**：导出后需删除文件首行由 mysqldump 打印的警告信息（`mysqldump: [Warning] Using a password ...`），否则导入时会 SQL 语法报错。

### 步骤 3.5：准备密钥环境变量（.env）

**所有敏感信息（数据库口令、加密密钥、第三方凭证）一律通过 `.env` 文件注入，严禁在 `docker-compose.yml` 中明文写死。**

```bash
# 首次部署：从模板复制
cp .env.example .env

# 然后编辑 .env，填入真实值（数据库密码、加密密钥等）
```

`.env` 已被 `.gitignore` 排除，不会进入版本库；`.env.example` 只含占位符，可安全提交。

> **密钥一致性（重要）**：`FINANCE_ENC_KEY` / `FINANCE_BLIND_KEY` 必须与数据加密时使用的密钥**完全一致**，否则已加密的账单商户名无法解密。

### 步骤 4：一键启动

进入 `docker/` 目录，执行：

```bash
docker compose up -d --build
```

- `-d`：后台运行
- `--build`：重新构建后端镜像

首次启动会拉取基础镜像 + 导入数据，约需 1~2 分钟。

### 步骤 5：验证

```bash
docker compose ps
```

预期四个容器全部 `Up`，其中 `mysql` 显示 `(healthy)`：

| 容器 | 端口 | 状态 |
|---|---|---|
| mysql | 3307→3306 | Up (healthy) |
| backend_1 | 8080→8080 | Up |
| backend_2 | 8081→8080 | Up |
| nginx | 80→80 | Up |

浏览器访问 `http://localhost` 即可打开系统。

---

## 五、负载均衡验证

### 5.1 轮询分发验证

连续请求后端接口，观察请求被分摊到两个实例：

```bash
for i in 1 2 3 4 5 6; do
  curl -s -o /dev/null -w "%{http_code}\n" http://localhost/api/login
done
```

随后对比两个后端的访问日志：

```bash
docker logs backend_1 --tail 10
docker logs backend_2 --tail 10
```

可看到请求被**轮询**分配给 backend_1、backend_2。

### 5.2 高可用 / 容错验证

停掉其中一个后端实例：

```bash
docker stop backend_2
```

刷新页面，**系统依然正常访问**（Nginx 自动将请求全部分给存活的 backend_1），证明负载均衡的容错能力。

恢复：

```bash
docker start backend_2
```

---

## 六、负载均衡策略说明（Nginx upstream）

当前采用 **轮询（Round-Robin）** 策略，即请求依次轮流分配给两个后端：

```nginx
upstream backend_cluster {
    server backend_1:8080;
    server backend_2:8080;
}
```

可选扩展策略：

| 策略 | 配置 | 说明 |
|---|---|---|
| 加权轮询 | `server backend_1:8080 weight=3;` | 性能强的实例多分请求 |
| IP 哈希 | `ip_hash;` | 同一客户端固定到同一后端（保持会话） |
| 最少连接 | `least_conn;` | 分给连接数最少的实例 |

---

## 七、常用运维命令

```bash
# 查看状态
docker compose ps

# 查看日志
docker logs backend_1 --tail 50
docker logs mysql --tail 50

# 停止 / 启动
docker compose stop
docker compose start

# 彻底停止并删除容器（保留数据卷）
docker compose down

# 彻底停止并删除容器 + 数据卷（会清空数据库，慎用）
docker compose down -v

# 重新构建并启动
docker compose up -d --build
```

---

## 八、关键配置说明

### 8.1 健康检查（解决启动顺序竞态）

MySQL 容器启动需要几秒初始化，后端若立即连接会因数据库未就绪而失败。通过 `healthcheck` + `depends_on: condition: service_healthy`，让后端**等待 MySQL 真正就绪**后再启动：

```yaml
mysql:
  healthcheck:
    test: ["CMD-SHELL", "mysqladmin ping -h localhost -uroot -p$${MYSQL_ROOT_PASSWORD}"]
    interval: 5s
    timeout: 3s
    retries: 10
    start_period: 30s

backend_1:
  depends_on:
    mysql:
      condition: service_healthy
```

### 8.2 端口映射（避免与宿主机 MySQL 冲突）

宿主机若已运行 MySQL（占用 3306），则 Docker 内 MySQL 映射为 `3307:3306`，避免端口冲突；后端通过容器内网络（`DB_HOST: mysql`）连接，不受端口映射影响。

### 8.3 环境变量注入

所有敏感信息通过 `.env` 文件 + 环境变量注入容器，`docker-compose.yml` 中只出现 `${VAR}` 引用，不含任何明文密钥：

| 变量 | 作用 |
|---|---|
| `MYSQL_ROOT_PASSWORD` / `MYSQL_DATABASE` | MySQL root 口令与初始化库名 |
| `DB_HOST` / `DB_PORT` / `DB_NAME` / `DB_USERNAME` / `DB_PASSWORD` | 后端数据库连接 |
| `FINANCE_ENC_KEY` | AES-GCM 加密密钥（商户名密文） |
| `FINANCE_BLIND_KEY` | HMAC 盲索引密钥（等值检索） |
| `BILL_DEDUP_HMAC_KEY` | 判重指纹 HMAC 盲索引密钥 |
| `LLM_API_KEY` | 大模型 API Key（可选，未配置则 LLM 兜底降级） |
| `ALIYUN_OCR_ACCESS_KEY_ID` / `ALIYUN_OCR_ACCESS_KEY_SECRET` | 阿里云 OCR 凭证（可选） |
| `ALIPAY_APP_ID` / `ALIPAY_PRIVATE_KEY` / `ALIPAY_PUBLIC_KEY` | 支付宝沙箱密钥（可选，未配置则降级 Mock） |

> **注意**：`FINANCE_ENC_KEY` / `FINANCE_BLIND_KEY` 必须与数据加密时使用的密钥**完全一致**，否则已加密的账单商户名无法解密。

### 8.4 密钥安全设计

本项目的密钥管理遵循「**密钥不进代码库**」原则：

1. **代码内零明文密钥**：`application.yml` 中所有密钥均为 `${ENV:默认值}` 占位形式，默认值仅用于本地开发兜底；支付宝沙箱私钥、公钥已从默认值中移除，改为留空降级 Mock。
2. **`.env` 统一注入**：Docker 部署的所有敏感值集中在 `.env`，该文件被 `.gitignore`（`**/*.env`）排除，绝不进版本库。
3. **模板分离**：`.env.example` 只含占位符说明，可安全提交，供新环境参考。
4. **本地私有配置隔离**：`application-local.yml` 承载本机运行的真实凭证（数据库口令、DeepSeek Key、阿里云 OCR、支付宝沙箱密钥），同样被 `.gitignore` 排除。

---

## 九、判重密钥更换与数据清理

当更换 `BILL_DEDUP_HMAC_KEY`（判重指纹 HMAC 密钥）时，历史账单的 `dedup_fingerprint` 是用旧密钥计算的，全部失效。若需彻底清空账单业务数据重新开始，执行：

```bash
docker exec -i mysql mysql -uroot -p<密码> match < mysql/clear-bills.sql
```

该脚本会清空以下账单业务表：

| 表 | 说明 |
|---|---|
| `txn` | 交易主表（加密账单） |
| `raw_record` | 原始记录 |
| `import_batch` | 导入批次 |
| `correction_event` | 用户校对事件 |
| `share_link` | 分享链接 |
| `txn_direction_bak_20261128` | 历史方向备份表（直接删除） |

**保留**（不影响新环境）：`app_user`（用户）、`account`（账户）、`category`（分类字典）、`sys_rule` / `user_rule`（规则）、`bayes_category_stat` / `bayes_word_freq`（**已训练的贝叶斯模型**）。

---

## 十、踩坑记录

| 问题 | 原因 | 解决 |
|---|---|---|
| 拉取镜像超时 | 国内无法访问 Docker Hub | 配置 `registry-mirrors` 镜像加速 |
| 端口 3306 冲突 | 宿主机已运行 MySQL | 改为 `3307:3306` 映射 |
| 后端 `Connection refused` | MySQL 未就绪即连接 | 加 healthcheck + `service_healthy` |
| `Table 'match.app_user' doesn't exist` | 建表脚本缺表 | 从现有库 mysqldump 导出完整结构 |
| init.sql 语法报错 | mysqldump 警告信息混入文件首行 | 删除首行 `mysqldump: [Warning]...` |
| 后端 `UnknownHostException: mysql` | MySQL 容器退出导致主机名解析失败 | 修复 init.sql 后 `down -v` 重新初始化 |
