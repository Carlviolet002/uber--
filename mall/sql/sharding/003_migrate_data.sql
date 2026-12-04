-- ============================================================
-- 存量数据迁移脚本（从单表 t_order 等 → 分片表）
-- ⚠️ 执行前先备份！建议停写或双写窗口执行。
-- 执行位置：在【源库】（当前 3306 的 mall_db）执行，按分片规则把数据分发。
--
-- 迁移策略：
--   ds0（本库）：保留 user_id % 2 = 0 的数据 → t_order_0 等
--   ds1（3307）：user_id % 2 = 1 的数据 → 导出后导入另一实例
-- 本脚本只处理 ds0 片（MOD=0）；ds1 片数据需用 004_export_ds1.sql 导出后导入。
-- ============================================================

-- ---------- 1. t_order：本库保留偶数 user_id ----------
-- ⚠️ 精准路由基因法：订单号末位必须 = user_id % 2。
--    改造前的历史订单号末位是随机位，这里在迁移时用 CONCAT 重写末位为基因（偶数片=0）。
--    新订单号格式：时间戳(14) + 随机(3) + 基因(1) = 18 位，故取 LEFT(order_no,17) + 基因。
--    碰撞风险：同 17 位前缀 + 同基因的概率极低，且 t_order_0 有单片唯一索引兜底。
INSERT INTO t_order_0 (id, order_no, uniq_token, user_id, shop_id, address_lng, address_lat,
  status, total, pay_amount, delivery_fee, delivery_type, created_at, pay_at, accept_at,
  assign_at, pickup_at, deliver_at, cancel_at, rider_id, create_time, update_time, deleted,
  cook_time, delivered_time, confirm_time, urge_count, urge_last_time, remark, tableware,
  expect_time, reviewed, activity_item_id, flash_price)
SELECT id, CONCAT(LEFT(order_no, 17), '0'), uniq_token, user_id, shop_id, address_lng, address_lat,
  status, total, pay_amount, delivery_fee, delivery_type, created_at, pay_at, accept_at,
  assign_at, pickup_at, deliver_at, cancel_at, rider_id, create_time, update_time, deleted,
  cook_time, delivered_time, confirm_time, urge_count, urge_last_time, remark, tableware,
  expect_time, reviewed, activity_item_id, flash_price
FROM t_order WHERE MOD(user_id, 2) = 0;

-- ---------- 2. t_order_detail：按关联订单的 user_id 分流（冗余 user_id） ----------
INSERT INTO t_order_detail_0 (order_id, user_id, dish_id, dish_name, num, unit_price, create_time)
SELECT d.order_id, o.user_id, d.dish_id, d.dish_name, d.num, d.unit_price, d.create_time
FROM t_order_detail d JOIN t_order o ON d.order_id = o.id
WHERE MOD(o.user_id, 2) = 0;

-- ---------- 3. t_flash_grab_log ----------
INSERT INTO t_flash_grab_log_0
SELECT * FROM t_flash_grab_log WHERE MOD(user_id, 2) = 0;

-- ---------- 4. t_chat_message：按 session_id 分流 ----------
INSERT INTO t_chat_message_0
SELECT * FROM t_chat_message WHERE MOD(session_id, 2) = 0;

-- ---------- 5. 广播表：两实例各一份（本库已有，无需迁移；确认 002 已建） ----------

-- 校验：源表偶数片行数 vs 分片表行数
SELECT 't_order even' AS tbl, COUNT(*) AS cnt FROM t_order WHERE MOD(user_id,2)=0
UNION ALL SELECT 't_order_0', COUNT(*) FROM t_order_0
UNION ALL SELECT 't_chat_message even', COUNT(*) FROM t_chat_message WHERE MOD(session_id,2)=0
UNION ALL SELECT 't_chat_message_0', COUNT(*) FROM t_chat_message_0;
