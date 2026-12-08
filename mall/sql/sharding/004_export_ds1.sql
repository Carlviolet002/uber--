-- ============================================================
-- 导出 ds1 片数据（奇数 user_id / 奇数 session_id）
-- 在【源库 3306】执行，导出结果为 INSERT 语句文本，再在 3307 实例执行导入。
--
-- 用法（务必加字符集参数，避免中文备注乱码）：
--   mysql -h127.0.0.1 -P3306 -umall -pmall@123 --default-character-set=utf8mb4 mall_db \
--         < 004_export_ds1.sql > ds1_data.sql
--   mysql -h127.0.0.1 -P3307 -umall -pmall@123 --default-character-set=utf8mb4 mall_db \
--         < ds1_data.sql
--
-- ⚠️ 前提：006 已在 3306 执行（t_order_detail 有 user_id 列），001 已在 3307 建好分片表。
-- ============================================================

-- ---------- 1. t_order 奇数片 → t_order_1（订单号重写为 21 位基因号） ----------
-- ⚠️ 精准路由基因法：奇数片订单号末位必须 = user_id % 2 = 1。
-- ⚠️ 不能只改末位：历史订单号「14 位时间戳 + 3 位随机」同秒只有 900 种，压测数据同秒上千单
--    会导致前缀重复撞 uk_order_no。改为「14 位时间戳 + 6 位组内序号 + 1 位基因」= 21 位。
SELECT CONCAT('INSERT INTO t_order_1 VALUES(',
  t.id, ',', QUOTE(CONCAT(LEFT(t.orig_no, 14), LPAD(t.rn, 6, '0'), '1')), ',',
  QUOTE(t.uniq_token), ',', t.user_id, ',', t.shop_id, ',',
  t.address_lng, ',', t.address_lat, ',', t.status, ',', t.total, ',', t.pay_amount, ',',
  t.delivery_fee, ',', QUOTE(t.delivery_type), ',',
  QUOTE(DATE_FORMAT(t.created_at,'%Y-%m-%d %H:%i:%s')), ',',
  IFNULL(QUOTE(DATE_FORMAT(t.pay_at,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  IFNULL(QUOTE(DATE_FORMAT(t.accept_at,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  IFNULL(QUOTE(DATE_FORMAT(t.assign_at,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  IFNULL(QUOTE(DATE_FORMAT(t.pickup_at,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  IFNULL(QUOTE(DATE_FORMAT(t.deliver_at,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  IFNULL(QUOTE(DATE_FORMAT(t.cancel_at,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  IFNULL(t.rider_id,'NULL'), ',',
  QUOTE(DATE_FORMAT(t.create_time,'%Y-%m-%d %H:%i:%s')), ',',
  QUOTE(DATE_FORMAT(t.update_time,'%Y-%m-%d %H:%i:%s')), ',',
  t.deleted, ',',
  IFNULL(QUOTE(DATE_FORMAT(t.cook_time,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  IFNULL(QUOTE(DATE_FORMAT(t.delivered_time,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  IFNULL(QUOTE(DATE_FORMAT(t.confirm_time,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  IFNULL(t.urge_count,'NULL'), ',',
  IFNULL(QUOTE(DATE_FORMAT(t.urge_last_time,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  IFNULL(QUOTE(t.remark),'NULL'), ',', IFNULL(t.tableware,'NULL'), ',',
  IFNULL(QUOTE(t.expect_time),'NULL'), ',', IFNULL(t.reviewed,'NULL'), ',',
  IFNULL(t.activity_item_id,'NULL'), ',', IFNULL(t.flash_price,'NULL'), ');'
)
FROM (
  SELECT o.*, o.order_no AS orig_no,
         ROW_NUMBER() OVER (PARTITION BY LEFT(o.order_no, 14) ORDER BY o.id) AS rn
  FROM t_order o
  WHERE MOD(o.user_id, 2) = 1
) t;

-- ---------- 2. t_order_detail 奇数片 → t_order_detail_1（保留原 id） ----------
SELECT CONCAT('INSERT INTO t_order_detail_1 VALUES(',
  d.id, ',', d.order_id, ',', o.user_id, ',', d.dish_id, ',', QUOTE(d.dish_name), ',',
  d.num, ',', d.unit_price, ',',
  QUOTE(DATE_FORMAT(d.create_time,'%Y-%m-%d %H:%i:%s')), ');'
)
FROM t_order_detail d JOIN t_order o ON d.order_id = o.id
WHERE MOD(o.user_id, 2) = 1;

-- ---------- 3. t_flash_grab_log 奇数片 → t_flash_grab_log_1 ----------
SELECT CONCAT('INSERT INTO t_flash_grab_log_1 VALUES(',
  id, ',', user_id, ',', QUOTE(idempotent_key), ',', item_id, ',', num, ',',
  IFNULL(QUOTE(order_no),'NULL'), ',', status, ',',
  QUOTE(DATE_FORMAT(create_time,'%Y-%m-%d %H:%i:%s')), ');'
) FROM t_flash_grab_log WHERE MOD(user_id, 2) = 1;

-- ---------- 4. t_chat_message 奇数片 → t_chat_message_1 ----------
SELECT CONCAT('INSERT INTO t_chat_message_1 VALUES(',
  id, ',', session_id, ',', sender_id, ',', QUOTE(sender_role), ',', receiver_id, ',',
  QUOTE(msg_type), ',', QUOTE(content), ',', is_read, ',',
  QUOTE(DATE_FORMAT(create_time,'%Y-%m-%d %H:%i:%s')), ');'
) FROM t_chat_message WHERE MOD(session_id, 2) = 1;

-- ---------- 5. 广播表 ----------
-- t_chat_session / t_chat_session_member 是广播表，两实例各保留【全量】一份，
-- 直接整表导出（结构相同，用 001/002 在 3307 建好后逐行导入即可）。
SELECT CONCAT('INSERT INTO t_chat_session VALUES(',
  id, ',', order_id, ',', QUOTE(peer_type), ',', user_id, ',', peer_id, ',',
  IFNULL(QUOTE(last_msg),'NULL'), ',',
  IFNULL(QUOTE(DATE_FORMAT(last_time,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  QUOTE(DATE_FORMAT(create_time,'%Y-%m-%d %H:%i:%s')), ');'
) FROM t_chat_session;

SELECT CONCAT('INSERT INTO t_chat_session_member VALUES(',
  id, ',', session_id, ',', QUOTE(role), ',', identity_id, ',', last_read_message_id, ',',
  QUOTE(DATE_FORMAT(join_time,'%Y-%m-%d %H:%i:%s')), ');'
) FROM t_chat_session_member;
