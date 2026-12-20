# Billsight · 多源账单管理与个人财务分析系统（后端）

Java 21 + Spring Boot 4 多模块后端。面向个人账单场景，提供 CSV / Excel / 支付截图 OCR / 支付宝·微信账单源等多通道采集、判重与跨源去重、规则 + 朴素贝叶斯两级共识分类（大模型兜底）、人工纠错闭环反哺、报表与消费洞察、分享链接、智能引擎评测，并以 Docker Compose 一键部署（双后端 + Nginx 负载均衡）。

> 智能应用开发比赛 · 赛题 B · 队伍：黎德锦 · 报名序号：2

---

## 模块架构

```
finance-bill-backend        聚合 POM，统一构建入口
├── finance-domain          领域层：POJO、Mapper 接口与 XML、枚举、加密配置
├── finance-common          公共层：账单解析器（CSV / Excel）、文件存储、JWT 过滤器、当前用户上下文、跨源匹配/转账检测
├── finance-service         业务层：登录、导入批次、账单源（文件/微信/支付宝+RPA）、匹配判重、规则、贝叶斯、分类、大模型、OCR、交易、报表、分享、引擎评测
└── finance-web             接入层：启动模块、13 个 Controller、全局异常处理、线程池与 OCR 配置
```

依赖方向：`web → service → common → domain`。三个库模块在 POM 中跳过 `repackage`，仅 `finance-web` 产出可执行 Jar。

## 技术栈

| 分类 | 选型 |
| --- | --- |
| 运行时 | JDK 21 |
| 框架 | Spring Boot 4.0.9、Spring Web MVC |
| 持久化 | MyBatis + MySQL 8.0（HikariCP 连接池） |
| 文件解析 | OpenCSV（流式逐行）、Apache POI（流式读取 Excel） |
| OCR | 阿里云 OCR SDK 3.1.3（支付详情页截图识别）+ 字段归一化 + 大模型兜底解析 |
| 大模型 | OpenAI 兼容协议（默认对接 DeepSeek），SSE 流式输出，超时熔断 |
| 安全 | JWT 登录态、AES-256-GCM 字段加密 + HMAC 盲索引、判重指纹 HMAC |
| 并发 | 自定义 ThreadPoolExecutor + CompletableFuture 异步解析 |
| 部署 | Docker Compose（MySQL + 双后端 + Nginx）、Nginx 轮询负载均衡 |
| 测试 | JUnit 5 + Mockito（8 个核心测试类 32 条用例；含 4 个上下文加载测试共 12 个测试类 47 条） |
| 构建 | Maven 3.9+（多模块） |

## 核心能力

1. **多通道采集**
   - 官方账单文件：CSV / Excel 动态表头映射、逐行流式解析，摘要列写入 `txn.summary`（商品说明）；
   - 支付截图 OCR：阿里云 OCR 识别 → `OcrFieldNormalizer` 字段归一化（兼容多种日期格式）→ 置信度校验，低置信度字段标记为可疑；
   - 支付宝 / 微信账单源：`POST /api/bill-source/{sourceType}/fetch` 触发，支付宝优先调用宿主机 RPA 常驻服务（Playwright 扫码），未配置或失败时自动降级沙箱 / Mock；微信账单走本地导出的 CSV 解析。
2. **判重与去重**
   - 批内 / 跨批判重：基于商户、金额、时间生成 HMAC 指纹，重复导入直接拦截并统计跳过条数；
   - 信用卡还款等内部划转由 `BillTransferDetector` 识别并跳过，不计入支出；
   - 跨账单重复交易由 `CrossSourceMatcher` 按卡号后四位、金额、方向做 24 小时窗口跨源去重。
3. **两级共识分类与大模型兜底**

   | 阶段 | 策略 |
   | --- | --- |
   | 并行判定 | 规则引擎（用户规则优先于系统规则）+ 朴素贝叶斯（`bayes_word_freq` 后验概率）各自独立出结论 |
   | 两级共识 | 一致 → `CONSENSUS` 共识采纳；仅规则 → `RULE` 规则优先；仅贝叶斯 → `NB`（低置信展示 Top3） |
   | 大模型兜底 | 两者均未命中才升级 `LLM`，3 秒超时回落贝叶斯，连续失败触发 `LlmCircuitBreaker` 熔断 |

4. **人工纠错闭环反哺**
   用户在待校对页修改分类（`PATCH /api/transactions/{id}/category`）或确认入库时提交批量修正（`POST /api/import-batches/{batchId}/confirm`），系统同步更新纠错记录 `correction_event`、用户规则命中计数与贝叶斯词频统计，下一次同类账单即可被规则或模型直接命中。
5. **敏感字段保护与双表溯源**
   交易对方以 `counterparty_enc`（AES-256-GCM）加密存储，检索通过 HMAC 盲索引列完成，无需解密全表；`raw_record` 永久保留原始行文本或 OCR 结构化结果，与 `txn` 通过 `batch_id` 关联，可回溯原始凭证。
6. **报表、洞察与分享**
   月度收支汇总、分类占比、趋势、TOP 消费、消费洞察（支持 SSE 流式生成）、月度报表导出；可生成带有效期与撤销能力的只读分享链接 `GET /api/share/r/{token}`。
7. **智能引擎与量化评测**
   `GET /api/engine/overview` 返回引擎运行指标；`GET /api/engine/eval?fold=5` 按 5 折交叉验证输出 accuracy / Macro-F1 / Precision / Recall 及各折明细，随人工修正样本沉淀实时复现。

## 数据库

共 12 张业务表，初始化脚本见 [`docker/mysql/init.sql`](docker/mysql/init.sql)（含结构、索引、种子数据）：

| 表名 | 作用 |
| --- | --- |
| `app_user` | 用户与登录凭证 |
| `account` | 资金账户（支付宝 / 微信 / 银行卡 / 信用卡） |
| `category` | 分类字典（支出 / 收入） |
| `import_batch` | 导入批次（来源、状态、总数、成功/失败/重复数、创建时间） |
| `txn` | 结构化交易（金额、方向、时间、商品说明、加密对方、分类与置信度、状态） |
| `raw_record` | 原始行 / OCR 原始 JSON，可溯源 |
| `sys_rule` / `user_rule` | 系统规则与用户规则 |
| `bayes_category_stat` / `bayes_word_freq` | 朴素贝叶斯词频与类别统计 |
| `correction_event` | 人工修正事件，用于反哺与评测样本 |
| `share_link` | 报表分享链接 |

其中 `txn` 的核心字段包括：`amount`、`direction`、`txn_time`、`summary`（商品说明）、`counterparty_enc` / `counterparty_blind`、`category_id`、`classify_source`（`CONSENSUS` / `RULE` / `NB` / `LLM` / `OCR_LLM`）、`ocr_confidence`、`status`（`PENDING_REVIEW` / `CONFIRMED`）、`batch_id`。

## 接口清单

后端共 13 个 Controller、31 个 REST 端点（另有 RPA 服务 2 个端点，详见《接口设计》文档）：

| Controller | 前缀 | 端点 |
| --- | --- | --- |
| LoginController | `/api/auth` | `POST /login` |
| FileController | `/api/files` | `POST /upload` |
| BillSourceController | `/api/bill-source` | `GET /list`、`POST /{sourceType}/fetch` |
| ImportBatchController | `/api/import-batches` | `GET`（分页）、`GET /{batchId}`、`GET /{batchId}/records`、`POST /{batchId}/confirm`、`POST /{batchId}/retry` |
| TransactionsController | `/api/transactions` | `GET`（分页/搜索）、`GET /{id}`、`PATCH /{id}/category` |
| CategoriesController | `/api/categories` | `GET` |
| CorrectionEventController | `/api/corrections` | `GET` |
| AccountsController | `/api/accounts` | `GET`、`POST`、`PUT /{id}`、`DELETE /{id}` |
| UserRuleController | `/api/user-rules` | `GET`、`DELETE /{id}` |
| ReportController | `/api/reports` | `GET /monthly`、`GET /insights`、`GET /llm-insight`、`GET /llm-insight/stream`（SSE）、`GET /monthly/export` |
| ShareController | `/api/share` | `POST /create`、`GET /mine`、`GET /r/{token}`、`POST /revoke/{token}` |
| EngineController | `/api/engine` | `GET /overview` |
| EvalController | `/api/engine` | `GET /eval` |

返回数据统一由 `Result` 包装：`code=1` 成功、`code=0` 失败，`msg` 为提示信息，`data` 为业务数据；异常由 `GlobalExceptionHandler` 统一转换为业务错误。

## 快速开始

### 方式一：Docker Compose 一键部署（推荐）

环境要求：Docker Desktop / Docker Engine + Compose v2。

```bash
cd docker
cp .env.example .env      # 按注释填写数据库口令、加密密钥、LLM/OCR/RPA 等可选配置
docker compose up -d --build
```

- 访问 `http://localhost`：Nginx 托管前端静态资源，并将 `/api` 轮询转发至 `backend_1`(8082) 与 `backend_2`(8081)；
- MySQL 映射在宿主机 `3307`，首次启动自动执行 `docker/mysql/init.sql`；
- 上传的账单截图/文件通过 `./uploads:/app/data/bills` 挂卷持久化到宿主机，容器重建不丢文件，双后端共享同一份上传目录；
- 低配云服务器请使用 `docker-compose.online.yml`（单后端、限制 JVM/MySQL 内存、默认关闭 RPA），详见 [`docker/DEPLOY.md`](docker/DEPLOY.md)。

> `.env` 已被 `.gitignore` 排除，请勿提交真实密钥；`docker/backend/*.jar` 与 `docker/frontend/dist` 同样不入库，由构建产物提供。

### 方式二：本地构建运行

环境要求：JDK 21、Maven 3.9+、MySQL 8.0+。

```bash
# 1. 初始化数据库（创建 match 库与 12 张表 + 种子数据）
mysql -u root -p < docker/mysql/init.sql

# 2. 准备本地私有配置（不进入版本库）
cp finance-web/src/main/resources/application-example.yml finance-web/src/main/resources/application-local.yml
#    填入数据库口令，以及可选的 LLM / OCR / 加密密钥

# 3. 构建
mvn -f finance-bill-backend/pom.xml clean package -DskipTests

# 4. 运行（默认 8080 端口）
java -jar finance-web/target/finance-web-0.0.1-SNAPSHOT.jar --spring.profiles.active=local
```

`application.yml` 中所有敏感配置均为环境变量占位（`DB_PASSWORD`、`LLM_API_KEY`、`ALIYUN_OCR_ACCESS_KEY_ID`、`ALIYUN_OCR_ACCESS_KEY_SECRET`、`FINANCE_ENC_KEY`、`FINANCE_BLIND_KEY`、`BILL_DEDUP_HMAC_KEY`、`RPA_BASE_URL`、`RPA_SHARED_KEY` 等），环境变量优先级高于配置文件。

### 运行测试

```bash
mvn -f finance-bill-backend/pom.xml test
```

核心业务测试共 8 个测试类 32 条用例：

| 模块 | 测试类 | 用例数 | 覆盖内容 |
| --- | --- | --- | --- |
| finance-common | `CsvBillParseImplTest` | 5 | CSV 表头映射、金额/方向/商品说明解析 |
| finance-common | `ExcelBillParseImplTest` | 1 | Excel 解析与 summary 写入 |
| finance-common | `CrossSourceMatcherTest` | 2 | 24 小时跨源去重匹配 |
| finance-service | `MatchServiceImplTest` | 4 | 判重指纹与内部划转跳过 |
| finance-service | `ClassificationServiceImplTest` | 5 | 规则 + 贝叶斯两级共识与大模型兜底 |
| finance-service | `BayesServiceImplTest` | 4 | 贝叶斯训练与后验概率 |
| finance-service | `OcrServiceImplTest` | 7 | OCR 异常处理、宽松时间格式、模糊提示与 LLM 兜底 |
| finance-service | `FileBillSourceTest` | 4 | 非账单图片/缺少金额图片的友好提示、CSV 解析路由 |

另有 4 个上下文加载/冒烟测试（`FinanceCommonApplicationTests` 1 条、`FinanceDomainApplicationTests` 1 条、`FinanceServiceApplicationTests` 0 条、`FinanceWebApplicationTests` 13 条，共 15 条），`mvn test` 实际执行 12 个测试类 47 条用例。

前端仓库：[billsight-frontend](https://github.com/xlucky-hash/billsight-frontend)（其余前端测试为 Vitest，41 条用例）。

## 目录结构

```
finance-bill-backend/pom.xml          聚合 POM
finance-domain/                       实体、Mapper 接口与 XML、枚举、加密配置
finance-common/
├── utlis/                            解析器、文件存储、JWT、过滤器、跨源匹配、卡号与内部划转识别
└── src/test/                         解析器与跨源匹配测试
finance-service/
├── service/                          服务接口与账单源抽象（BillSource）
├── service/impl/                     登录、导入、匹配、规则、贝叶斯、分类、LLM、OCR、交易、报表、分享、引擎评测
└── service/aliPay/                   支付宝 CSV 解析器与支付宝/模拟账单源
finance-web/
├── controller/                       13 个 REST Controller
├── config/                           线程池、OCR 客户端
├── handler/                          全局异常处理
└── resources/                        application.yml / application-example.yml
docker/
├── docker-compose.yml                双后端 + Nginx 本地/答辩部署
├── docker-compose.online.yml         线上单后端低配部署
├── mysql/init.sql                    数据库初始化脚本
├── nginx/nginx.conf                  静态资源 + /api 反向代理与负载均衡
└── DEPLOY.md                         部署手册
sql/                                  历史迁移与加密迁移脚本
testdata/                             信用卡内部划转 / 跨源去重演示数据
```

## 已知限制

1. 仅提供 HTTP 访问，生产环境建议在前置 Nginx 配置 HTTPS。
2. 导入的原图保存在容器内目录且未挂载数据卷，重建后端容器会丢失已上传原图（数据本身已入库，不受影响）。
3. OCR 对未识别到金额的非账单截图直接按导入失败处理，提示信息不够细化。
4. 表结构通过 `init.sql` 手工执行，尚未接入 Flyway / Liquibase。
5. 大模型仅在两级共识均未命中时兜底调用，超时为固定 3 秒，未做动态调整。
6. 并发导入依赖数据库唯一约束与批次状态兜底，未引入分布式锁。

## 相关文档

需求分析、原型设计、数据库设计、接口设计、初步验证等技术文档随比赛材料提交；部署细节见 [`docker/DEPLOY.md`](docker/DEPLOY.md)。
