-- ============================================================
-- 回滚脚本（分片表 → 合并回单表）
-- ⚠️ 仅用于分片失败时回滚；执行前确认单表已备份！
-- 在【源库】执行，把两片数据合并回原单表。
-- ============================================================

-- 1. t_order 合并（ds0 片在本库）
INSERT IGNORE INTO t_order SELECT * FROM t_order_0;
-- ds1 片数据需先从 3307 导回，模式同 004_export_ds1.sql（把 t_order_1 → t_order）

-- 2. t_order_detail 合并（注意补回冗余 user_id 不需要，原表无此列）
INSERT IGNORE INTO t_order_detail (id, order_id, dish_id, dish_name, num, unit_price, create_time)
SELECT id, order_id, dish_id, dish_name, num, unit_price, create_time FROM t_order_detail_0;

-- 3. t_flash_grab_log 合并
INSERT IGNORE INTO t_flash_grab_log SELECT * FROM t_flash_grab_log_0;

-- 4. t_chat_message 合并
INSERT IGNORE INTO t_chat_message SELECT * FROM t_chat_message_0;

-- 校验：合并后行数
SELECT 't_order' AS tbl, COUNT(*) FROM t_order
UNION ALL SELECT 't_order_0', COUNT(*) FROM t_order_0;
