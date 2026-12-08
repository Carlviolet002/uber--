-- ============================================================
-- 给原 t_order_detail 补 user_id 列（兼容非分片 real 模式）
-- 背景：分库分表改造后，OrderDetail 实体与 insertBatch SQL 都带 user_id；
--       非分片模式（mock H2 / 未开分片的 real）的 t_order_detail 也必须有此列。
-- 执行位置：mall_db（当前 3306 单库）
--   mysql -u mall -p mall_db < sql/sharding/006_add_user_id_to_detail.sql
-- 幂等：用 information_schema 判断列/索引是否存在，避免重复 ADD 报错。
-- ============================================================

SET @col = (SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_order_detail' AND COLUMN_NAME = 'user_id');
SET @ddl = IF(@col = 0,
  'ALTER TABLE t_order_detail ADD COLUMN user_id BIGINT NOT NULL DEFAULT 0 COMMENT ''冗余分片键'' AFTER order_id',
  'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- 回填：用订单的 user_id 补齐历史明细
UPDATE t_order_detail d JOIN t_order o ON d.order_id = o.id
SET d.user_id = o.user_id
WHERE d.user_id = 0;

-- 索引：同样用 information_schema 判重，保证脚本可重复执行
SET @idx = (SELECT COUNT(*) FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_order_detail'
              AND INDEX_NAME = 'idx_detail_user');
SET @ddl = IF(@idx = 0,
  'CREATE INDEX idx_detail_user ON t_order_detail (user_id)',
  'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;
