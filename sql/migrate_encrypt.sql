-- ============================================================
-- 加密框架升级迁移脚本（对已存在的 match 库执行，勿重复执行 setup.sql）
-- 适用：已有存量账单数据的数据库，从「明文存储」升级到「密文存储」
-- 用法：mysql -u root -p match < sql/migrate_encrypt.sql
-- ============================================================

-- 1. 给 txn 表新增商户名盲索引列（如果还没有）
ALTER TABLE `txn`
    ADD COLUMN `counterparty_blind` varchar(64) COLLATE utf8mb4_unicode_ci DEFAULT NULL
    COMMENT '商户名HMAC盲索引(等值搜索用,替代LIKE)' AFTER `counterparty_enc`;

-- 2. 为盲索引等值查询建索引
ALTER TABLE `txn`
    ADD KEY `idx_user_counterparty_blind` (`user_id`, `counterparty_blind`);

-- ============================================================
-- 说明：
-- 上述 SQL 只负责「加列」。存量明文数据的「加密 + 盲索引回填」必须在应用层完成，
-- 因为 AES-256-GCM 依赖 Java 侧随机 IV 与密钥派生，SQL 无法实现。
--
-- 推荐迁移步骤（平滑过渡，不中断服务）：
--   ① 先执行本脚本加列；
--   ② 应用启动时把 finance.enc.enabled 置为 false（透传明文，不加密不解密）；
--   ③ 运行一次性迁移（见下方示例逻辑），把存量 counterparty_enc 明文：
--        - 用 AesGcmEncryptor.encrypt() 加密后回写 counterparty_enc；
--        - 用 AesGcmEncryptor.blindIndex() 回填 counterparty_blind；
--   ④ 迁移完成后把 finance.enc.enabled 置为 true，重启生效。
--
-- 迁移逻辑示意（可做成一个 CommandLineRunner 或一次性 Controller）：
--   List<Txn> all = txnMapper.selectAll();  // 需临时加一个 selectAll
--   for (Txn t : all) {
--       String plain = t.getCounterpartyEnc();       // 此时还是明文
--       t.setCounterpartyEnc(AesGcmEncryptor.encrypt(plain, key));
--       t.setCounterpartyBlind(AesGcmEncryptor.blindIndex(plain, blindKey));
--       txnMapper.updateEncryptFields(t);            // 需临时加一个 update 语句
--   }
-- ============================================================
