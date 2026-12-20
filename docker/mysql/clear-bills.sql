-- ============================================================
-- 账单数据清空脚本（配合判重 HMAC 密钥更换）
-- 背景：判重指纹密钥 BILL_DEDUP_HMAC_KEY 更换为新的安全值后，
--       历史账单的 dedup_fingerprint 是用旧密钥计算的，将全部失效。
--       按约定清空全部账单业务数据，保留用户/账户/分类/规则/贝叶斯模型。
--
-- 执行方式（在 mysql 容器内）：
--   docker exec -i mysql mysql -uroot -p<密码> match < clear-bills.sql
-- 或进入容器后 source。
-- ============================================================

USE `match`;

-- 关闭外键检查（本库无外键约束，此处仅为保险）
SET FOREIGN_KEY_CHECKS = 0;

-- 1. 交易主表（1520 条加密账单）
TRUNCATE TABLE `txn`;

-- 2. 原始记录表
TRUNCATE TABLE `raw_record`;

-- 3. 导入批次表
TRUNCATE TABLE `import_batch`;

-- 4. 用户校对事件表
TRUNCATE TABLE `correction_event`;

-- 5. 分享链接表
TRUNCATE TABLE `share_link`;

-- 6. 方向备份表（历史迁移遗留，直接删除）
DROP TABLE IF EXISTS `txn_direction_bak_20261128`;

SET FOREIGN_KEY_CHECKS = 1;

-- ============================================================
-- 以下表【保留】，请勿清空：
--   app_user         —— 用户（登录账号）
--   account          —— 账户
--   category         —— 分类字典
--   sys_rule         —— 系统规则（分类规则）
--   user_rule        —— 用户自定义规则
--   bayes_category_stat —— 贝叶斯模型（类别统计，已训练）
--   bayes_word_freq  —— 贝叶斯模型（词频，已训练）
-- ============================================================
