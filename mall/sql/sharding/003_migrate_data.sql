-- ============================================================
-- 存量数据迁移脚本（从单表 t_order 等 → 分片表）
-- ⚠️ 执行前先备份！建议停写或双写窗口执行。
-- 备份命令（必须带主键，否则 005 回滚的 UPDATE JOIN 会退化成全表扫描）：
--   CREATE TABLE t_order_bak AS SELECT * FROM t_order;
--   ALTER TABLE t_order_bak ADD PRIMARY KEY (id);
-- 执行位置：在【源库】（当前 3306 的 mall_db）执行，按分片规则把数据分发。
--
-- 迁移策略：
--   ds0（本库）：保留 user_id % 2 = 0 的数据 → t_order_0 等
--   ds1（3307）：user_id % 2 = 1 的数据 → 导出后导入另一实例
-- 本脚本只处理 ds0 片（MOD=0）；ds1 片数据需用 004_export_ds1.sql 导出后导入。
-- ============================================================

-- ---------- 1. t_order：本库保留偶数 user_id ----------
-- ⚠️ 精准路由基因法：订单号末位必须 = user_id % 2。
--    改造前的历史订单号末位是随机位，必须重写为基因（偶数片=0）。
-- ⚠️ 不能只改末位：历史订单号是「14 位时间戳 + 3 位随机」，同秒内随机位只有 900 种，
--    压测数据同秒上千单会导致前 17 位大量重复，只改末位会撞 uk_order_no。
--    故改为「14 位时间戳 + 6 位组内序号 + 1 位基因」= 21 位，与新的生成规则一致，
--    单秒容量 99 万，实测 0 冲突。窗口函数按「同秒」分组编号（ORDER BY id 保证可重复执行）。
INSERT INTO t_order_0 (id, order_no, uniq_token, user_id, shop_id, address_lng, address_lat,
  status, total, pay_amount, delivery_fee, delivery_type, created_at, pay_at, accept_at,
  assign_at, pickup_at, deliver_at, cancel_at, rider_id, create_time, update_time, deleted,
  cook_time, delivered_time, confirm_time, urge_count, urge_last_time, remark, tableware,
  expect_time, reviewed, activity_item_id, flash_price)
SELECT t.id,
  CONCAT(LEFT(t.orig_no, 14), LPAD(t.rn, 6, '0'), '0') AS order_no,
  t.uniq_token, t.user_id, t.shop_id, t.address_lng, t.address_lat,
  t.status, t.total, t.pay_amount, t.delivery_fee, t.delivery_type, t.created_at,
  t.pay_at, t.accept_at, t.assign_at, t.pickup_at, t.deliver_at, t.cancel_at, t.rider_id,
  t.create_time, t.update_time, t.deleted, t.cook_time, t.delivered_time, t.confirm_time,
  t.urge_count, t.urge_last_time, t.remark, t.tableware, t.expect_time, t.reviewed,
  t.activity_item_id, t.flash_price
FROM (
  SELECT o.*, o.order_no AS orig_no,
         ROW_NUMBER() OVER (PARTITION BY LEFT(o.order_no, 14) ORDER BY o.id) AS rn
  FROM t_order o
  WHERE MOD(o.user_id, 2) = 0
) t;

-- ---------- 2. t_order_detail：按关联订单的 user_id 分流（冗余 user_id） ----------
-- ⚠️ 必须显式带 id：分片表的 id 已改为 NOT NULL 且无 AUTO_INCREMENT（雪花由应用生成），
--    不带 id 会直接报 "Field 'id' doesn't have a default value"；同时保留原 id 也便于回滚对齐。
INSERT INTO t_order_detail_0 (id, order_id, user_id, dish_id, dish_name, num, unit_price, create_time)
SELECT d.id, d.order_id, o.user_id, d.dish_id, d.dish_name, d.num, d.unit_price, d.create_time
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
