-- ============================================================
-- 导出 ds1 片数据（奇数 user_id / 奇数 session_id）
-- 在【源库】执行，导出结果为 INSERT 语句，再在 3307 实例执行导入。
--
-- 用法：
--   mysql -u mall -p mall_db < 004_export_ds1.sql > ds1_data.sql
--   mysql -h127.0.0.1 -P3307 -u mall -p mall_db < ds1_data.sql
-- ============================================================

-- t_order 奇数片 → t_order_1
-- ⚠️ 精准路由基因法：奇数片订单号末位重写为 1（与 user_id%2 一致）
SELECT CONCAT('INSERT INTO t_order_1 VALUES(',
  id, ',', QUOTE(CONCAT(LEFT(order_no, 17), '1')), ',', QUOTE(uniq_token), ',', user_id, ',', shop_id, ',',
  address_lng, ',', address_lat, ',', status, ',', total, ',', pay_amount, ',',
  delivery_fee, ',', QUOTE(delivery_type), ',',
  QUOTE(DATE_FORMAT(created_at,'%Y-%m-%d %H:%i:%s')), ',',
  IFNULL(QUOTE(DATE_FORMAT(pay_at,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  IFNULL(QUOTE(DATE_FORMAT(accept_at,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  IFNULL(QUOTE(DATE_FORMAT(assign_at,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  IFNULL(QUOTE(DATE_FORMAT(pickup_at,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  IFNULL(QUOTE(DATE_FORMAT(deliver_at,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  IFNULL(QUOTE(DATE_FORMAT(cancel_at,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  IFNULL(rider_id,'NULL'), ',',
  QUOTE(DATE_FORMAT(create_time,'%Y-%m-%d %H:%i:%s')), ',',
  QUOTE(DATE_FORMAT(update_time,'%Y-%m-%d %H:%i:%s')), ',',
  deleted, ',',
  IFNULL(QUOTE(DATE_FORMAT(cook_time,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  IFNULL(QUOTE(DATE_FORMAT(delivered_time,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  IFNULL(QUOTE(DATE_FORMAT(confirm_time,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  IFNULL(urge_count,'NULL'), ',',
  IFNULL(QUOTE(DATE_FORMAT(urge_last_time,'%Y-%m-%d %H:%i:%s')),'NULL'), ',',
  IFNULL(QUOTE(remark),'NULL'), ',', IFNULL(tableware,'NULL'), ',',
  IFNULL(QUOTE(expect_time),'NULL'), ',', IFNULL(reviewed,'NULL'), ',',
  IFNULL(activity_item_id,'NULL'), ',', IFNULL(flash_price,'NULL'), ');'
) FROM t_order WHERE MOD(user_id, 2) = 1;

-- 提示：t_order_detail / t_flash_grab_log / t_chat_message 的 ds1 导出语句结构类似，
--       按相同模式（MOD=1 过滤 + 对应列名）生成即可；实际迁移时建议用 DataX / 自写脚本批量处理。
