-- ============================================================
-- 回滚脚本（分片表 → 合并回单表）
-- ⚠️ 仅用于分片失败时回滚；执行前确认 t_order_bak 存在。
-- 在【源库 3306】执行，把两片数据合并回原单表。
--
-- 回滚前必须确认：
--   1) 3306 已存在 t_order_bak（003 迁移前的整表快照，保留原始 order_no）；
--      若没有，说明迁移前未备份 —— 此时 order_no 无法还原成原始随机位，只能接受重写后的号。
--   2) ds1（3307）的数据已按 004_export_ds1.sql 反向导出为 INSERT INTO t_order 并导入本库。
--
-- 为什么需要 t_order_bak：
--   003/004 迁移时把订单号重写为「14 位时间戳 + 6 位序号 + 1 位基因」，
--   原始随机位已不可逆推，只能从备份表取回。
-- ============================================================

-- ---------- 0. 还原原始 order_no（从 t_order_bak 按 id 对齐） ----------
-- 分片表里的 id 与源表一致（迁移时显式带 id），故可直接按 id 关联回填。
UPDATE t_order o JOIN t_order_bak b ON o.id = b.id
SET o.order_no = b.order_no;

-- ---------- 1. t_order 合并（ds0 片在本库） ----------
-- 用 UPDATE 已还原 order_no，这里只补 ds0 片里在源表中缺失的行（理论上不应有）。
INSERT IGNORE INTO t_order SELECT * FROM t_order_0;
-- 合并后再按 bak 校正一次 order_no（INSERT 进来的行是重写后的号）
UPDATE t_order o JOIN t_order_bak b ON o.id = b.id
SET o.order_no = b.order_no;

-- ds1 片数据需先从 3307 导回：把 004_export_ds1.sql 里的 "INSERT INTO t_order_1"
-- 替换为 "INSERT INTO t_order" 后执行，模式同 004。

-- ---------- 2. t_order_detail 合并 ----------
-- 003 迁移时已显式保留原 id，可直接按 id 合并，不会错位。
-- 注意：源表 t_order_detail 在 006 之后已有 user_id 列，这里显式列出避免列数不匹配。
INSERT IGNORE INTO t_order_detail (id, order_id, user_id, dish_id, dish_name, num, unit_price, create_time)
SELECT id, order_id, user_id, dish_id, dish_name, num, unit_price, create_time FROM t_order_detail_0;

-- ---------- 3. t_flash_grab_log 合并 ----------
INSERT IGNORE INTO t_flash_grab_log (id, user_id, idempotent_key, item_id, num, order_no, status, create_time)
SELECT id, user_id, idempotent_key, item_id, num, order_no, status, create_time FROM t_flash_grab_log_0;

-- ---------- 4. t_chat_message 合并 ----------
INSERT IGNORE INTO t_chat_message
  (id, session_id, sender_id, sender_role, receiver_id, msg_type, content, is_read, create_time)
SELECT id, session_id, sender_id, sender_role, receiver_id, msg_type, content, is_read, create_time
FROM t_chat_message_0;

-- ---------- 5. 校验 ----------
SELECT 't_order' AS tbl, COUNT(*) AS cnt FROM t_order
UNION ALL SELECT 't_order_0', COUNT(*) FROM t_order_0
UNION ALL SELECT 't_order_detail', COUNT(*) FROM t_order_detail
UNION ALL SELECT 't_order_detail_0', COUNT(*) FROM t_order_detail_0
UNION ALL SELECT 'order_no 未还原数', COUNT(*) FROM t_order o
  JOIN t_order_bak b ON o.id = b.id WHERE o.order_no <> b.order_no;
