-- ============================================================
-- 分库分表初始化 DDL（双实例 · 每表两片）
-- 执行位置：两个 MySQL 实例各执行一次（3306 → ds0 片，3307 → ds1 片）
--   ds0: mysql -h127.0.0.1 -P3306 -u mall -pmall@123 mall_db < 001_init_sharding.sql
--   ds1: mysql -h127.0.0.1 -P3307 -u mall -pmall@123 mall_db < 001_init_sharding.sql
--
-- 分片规则（MOD 2）：
--   t_order          → user_id % 2 → t_order_0 / t_order_1
--   t_order_detail   → user_id % 2 → t_order_detail_0 / t_order_detail_1（绑定表，冗余 user_id）
--   t_flash_grab_log → user_id % 2 → t_flash_grab_log_0 / t_flash_grab_log_1
--   t_chat_message   → session_id % 2 → t_chat_message_0 / t_chat_message_1
--   广播表 t_chat_session / t_chat_session_member 两实例各一份（沿用原表结构，见 002）
--
-- ⚠️ 唯一性：基因法保证同一 user 的订单（含同一 uniq_token）路由到同一片，
--    因此【单片内 UNIQUE = 全局唯一】。order_no / uniq_token 必须建 UNIQUE KEY，
--    否则 persistOrder 的 DuplicateKeyException 幂等兜底永远不触发。
-- ⚠️ 主键：一律去掉 AUTO_INCREMENT，改由应用侧雪花 ID（MyBatis-Plus ASSIGN_ID）生成。
--    分片表各自自增会在多张物理表间产生相同 id，updateById / selectById 全路由时串改数据。
-- ⚠️ 幂等：全部 CREATE TABLE IF NOT EXISTS，可重复执行。
-- ============================================================

-- ---------- 1. t_order 分片表（雪花主键 + 单片唯一约束） ----------
CREATE TABLE IF NOT EXISTS t_order_0 (
  id BIGINT NOT NULL PRIMARY KEY COMMENT '雪花ID（应用侧 ASSIGN_ID 生成，非自增）',
  order_no VARCHAR(32) NOT NULL,
  uniq_token VARCHAR(64),
  user_id BIGINT NOT NULL,
  shop_id BIGINT NOT NULL,
  address_lng DOUBLE NOT NULL,
  address_lat DOUBLE NOT NULL,
  status TINYINT NOT NULL DEFAULT 1,
  total DECIMAL(10,2) NOT NULL,
  pay_amount DECIMAL(10,2) NOT NULL,
  delivery_fee DECIMAL(10,2) NOT NULL DEFAULT 0.00,
  delivery_type VARCHAR(16) NOT NULL DEFAULT 'DELIVERY',
  created_at DATETIME DEFAULT CURRENT_TIMESTAMP,
  pay_at DATETIME, accept_at DATETIME, assign_at DATETIME, pickup_at DATETIME,
  deliver_at DATETIME, cancel_at DATETIME, rider_id BIGINT,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  deleted TINYINT NOT NULL DEFAULT 0,
  cook_time DATETIME, delivered_time DATETIME, confirm_time DATETIME,
  urge_count INT DEFAULT 0, urge_last_time DATETIME,
  remark VARCHAR(255), tableware INT DEFAULT 1, expect_time VARCHAR(50),
  reviewed TINYINT DEFAULT 0,
  activity_item_id BIGINT COMMENT '神抢手活动项ID',
  flash_price DECIMAL(10,2) COMMENT '秒杀快照价',
  UNIQUE KEY uk_order_no (order_no),
  UNIQUE KEY uk_uniq_token (uniq_token),
  KEY idx_order_user (user_id),
  KEY idx_order_shop (shop_id),
  KEY idx_order_rider (rider_id),
  KEY idx_order_status (status),
  KEY idx_order_created (created_at),
  KEY idx_order_status_ctime (status, create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS t_order_1 LIKE t_order_0;

-- ---------- 2. t_order_detail 分片表（冗余 user_id 作分片键，绑定表） ----------
CREATE TABLE IF NOT EXISTS t_order_detail_0 (
  id BIGINT NOT NULL PRIMARY KEY COMMENT '雪花ID（应用侧生成，非自增）',
  order_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL COMMENT '冗余分片键，与 t_order 同片（绑定表）',
  dish_id BIGINT NOT NULL,
  dish_name VARCHAR(64) NOT NULL,
  num INT NOT NULL,
  unit_price DECIMAL(10,2) NOT NULL,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  KEY idx_detail_order (order_id),
  KEY idx_detail_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS t_order_detail_1 LIKE t_order_detail_0;

-- ---------- 3. t_flash_grab_log 分片表 ----------
CREATE TABLE IF NOT EXISTS t_flash_grab_log_0 (
  id BIGINT NOT NULL PRIMARY KEY COMMENT '雪花ID（应用侧生成，非自增）',
  user_id BIGINT NOT NULL,
  idempotent_key VARCHAR(64) NOT NULL,
  item_id BIGINT NOT NULL,
  num INT NOT NULL,
  order_no VARCHAR(32) COMMENT '成功落单后的订单号',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0受理/1成功/2失败',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_user_key (user_id, idempotent_key),
  KEY idx_item (item_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='神抢手抢购去重/流水';

CREATE TABLE IF NOT EXISTS t_flash_grab_log_1 LIKE t_flash_grab_log_0;

-- ---------- 4. t_chat_message 分片表（含 sender_role） ----------
CREATE TABLE IF NOT EXISTS t_chat_message_0 (
  id BIGINT NOT NULL PRIMARY KEY COMMENT '雪花ID（应用侧生成，非自增）',
  session_id BIGINT NOT NULL COMMENT '会话ID（分片键）',
  sender_id BIGINT NOT NULL COMMENT '发送方身份ID',
  sender_role VARCHAR(8) NOT NULL DEFAULT 'USER' COMMENT '发送方角色 USER|SHOP|RIDER',
  receiver_id BIGINT NOT NULL DEFAULT 0 COMMENT '历史兼容字段',
  msg_type VARCHAR(8) NOT NULL COMMENT 'TEXT|IMAGE|LOCATION|ORDER_CARD|SYSTEM',
  content TEXT NOT NULL COMMENT '文本/图片URL/位置JSON/订单卡片JSON',
  is_read TINYINT NOT NULL DEFAULT 0,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_session_time (session_id, id),
  KEY idx_receiver_read (receiver_id, is_read)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='聊天消息';

CREATE TABLE IF NOT EXISTS t_chat_message_1 LIKE t_chat_message_0;
