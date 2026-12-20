-- ============================================================
-- 2026-12-19 信用卡跨源去重 + 判重唯一索引
-- 适用：已有库（本地 docker / 线上 CVM）
-- 说明：执行前请先备份 txn 表；本地 2012 条、线上 1872 条均已核对
--       「非空指纹无重复」，线上部分旧数据指纹为 NULL，
--       MySQL 唯一索引允许多个 NULL，不受影响。
-- 用法：mysql --default-character-set=utf8mb4 -uroot -p < 库名> < migration_20261219_creditcard_dedup.sql
-- ============================================================

-- 1) 防御性清理重复指纹（保留最早一条；当前两库均 0 条命中）
DELETE t1 FROM txn t1
JOIN txn t2
  ON t1.user_id = t2.user_id
 AND t1.dedup_fingerprint = t2.dedup_fingerprint
 AND t1.dedup_fingerprint IS NOT NULL
 AND t1.id > t2.id;

-- 2) 新增卡尾号列（跨源判重）
ALTER TABLE txn
  ADD COLUMN card_last4 CHAR(4) NULL COMMENT '支付卡尾号(信用卡跨源判重用)' AFTER txn_type_raw;

-- 3) 普通索引升级为唯一索引：并发重复导入由数据库兜底幂等
ALTER TABLE txn
  DROP INDEX idx_user_fp,
  ADD UNIQUE KEY uk_user_fp (user_id, dedup_fingerprint);

-- 4) 跨源判重查询索引
ALTER TABLE txn ADD KEY idx_user_card_time (user_id, card_last4, txn_time);
