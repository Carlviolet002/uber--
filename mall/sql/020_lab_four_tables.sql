-- 仅隔离实验库。先建共享表与 017 普通交易表。real,sharding,trade-lab 使用一个数据源。
-- MySQL 8. 仅创建空目标表。已存在时停止，不覆盖旧表。
CREATE TABLE lab_t_order_0 (
    route_slot INT NOT NULL,
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_no VARCHAR(32) NOT NULL UNIQUE,
  uniq_token VARCHAR(64) UNIQUE,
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
  pay_at DATETIME,
  accept_at DATETIME,
  assign_at DATETIME,
  pickup_at DATETIME,
  deliver_at DATETIME,
  cancel_at DATETIME,
  rider_id BIGINT,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  deleted TINYINT NOT NULL DEFAULT 0,
  cook_time DATETIME,
  delivered_time DATETIME,
  confirm_time DATETIME,
  urge_count INT DEFAULT 0,
  urge_last_time DATETIME,
  remark VARCHAR(255),
  tableware INT DEFAULT 1,
  expect_time VARCHAR(50),
  reviewed TINYINT DEFAULT 0,
  activity_item_id BIGINT COMMENT '神抢手活动项ID(非秒杀单为NULL)',
  flash_price DECIMAL(10,2) COMMENT '秒杀快照价(非秒杀单为NULL)'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE INDEX idx_order_user ON lab_t_order_0 (user_id);
CREATE INDEX idx_order_shop ON lab_t_order_0 (shop_id);
CREATE INDEX idx_order_rider ON lab_t_order_0 (rider_id);
CREATE INDEX idx_order_status ON lab_t_order_0 (status);
CREATE INDEX idx_order_created ON lab_t_order_0 (created_at);
CREATE TABLE lab_t_order_1 LIKE lab_t_order_0;
CREATE TABLE lab_t_order_2 LIKE lab_t_order_0;
CREATE TABLE lab_t_order_3 LIKE lab_t_order_0;
CREATE TABLE lab_t_order_detail_0 (
    route_slot INT NOT NULL,
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL,
  user_id BIGINT NOT NULL DEFAULT 0 COMMENT '冗余分片键（与订单 user_id 一致），绑定表同片',
  dish_id BIGINT NOT NULL,
  dish_name VARCHAR(64) NOT NULL,
  num INT NOT NULL,
  unit_price DECIMAL(10,2) NOT NULL,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE INDEX idx_detail_order ON lab_t_order_detail_0 (order_id);
CREATE INDEX idx_detail_user ON lab_t_order_detail_0 (user_id);
CREATE TABLE lab_t_order_detail_1 LIKE lab_t_order_detail_0;
CREATE TABLE lab_t_order_detail_2 LIKE lab_t_order_detail_0;
CREATE TABLE lab_t_order_detail_3 LIKE lab_t_order_detail_0;
CREATE TABLE lab_t_order_status_log_0 (
    route_slot INT NOT NULL,
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL,
  from_status TINYINT,
  to_status TINYINT NOT NULL,
  operator_type VARCHAR(16) NOT NULL,
  operator_id BIGINT,
  time DATETIME DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE INDEX idx_log_order ON lab_t_order_status_log_0 (order_id);
CREATE TABLE lab_t_order_status_log_1 LIKE lab_t_order_status_log_0;
CREATE TABLE lab_t_order_status_log_2 LIKE lab_t_order_status_log_0;
CREATE TABLE lab_t_order_status_log_3 LIKE lab_t_order_status_log_0;
CREATE TABLE lab_t_payment_mock_0 (
    route_slot INT NOT NULL,
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_no VARCHAR(32) NOT NULL,
  trade_no VARCHAR(64) NOT NULL,
  pay_amount DECIMAL(10,2) NOT NULL,
  callback_time DATETIME DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE lab_t_payment_mock_1 LIKE lab_t_payment_mock_0;
CREATE TABLE lab_t_payment_mock_2 LIKE lab_t_payment_mock_0;
CREATE TABLE lab_t_payment_mock_3 LIKE lab_t_payment_mock_0;
CREATE TABLE lab_t_outbox_0 (
    route_slot INT NOT NULL,
  id BIGINT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  order_no VARCHAR(32),
  available_at DATETIME,
  trace_id VARCHAR(36),
  claim_id VARCHAR(36),
  event_type VARCHAR(64) NOT NULL,
  payload TEXT NOT NULL,
  delay_minutes BIGINT DEFAULT 0,
  status TINYINT NOT NULL DEFAULT 0,
  retry_count INT NOT NULL DEFAULT 0,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  sent_time DATETIME
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE INDEX idx_outbox_status ON lab_t_outbox_0 (status, id);
CREATE INDEX idx_event_order ON lab_t_outbox_0 (order_no);
CREATE TABLE lab_t_outbox_1 LIKE lab_t_outbox_0;
CREATE TABLE lab_t_outbox_2 LIKE lab_t_outbox_0;
CREATE TABLE lab_t_outbox_3 LIKE lab_t_outbox_0;
CREATE TABLE lab_t_flash_grab_log_0 (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  idempotent_key VARCHAR(64) NOT NULL,
  item_id BIGINT NOT NULL,
  num INT NOT NULL,
  order_no VARCHAR(32),
  status TINYINT NOT NULL DEFAULT 0,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_user_key (user_id, idempotent_key)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE INDEX idx_grab_balance ON lab_t_flash_grab_log_0 (item_id, status, num);
CREATE TABLE lab_t_flash_grab_log_1 LIKE lab_t_flash_grab_log_0;
CREATE TABLE lab_t_flash_grab_log_2 LIKE lab_t_flash_grab_log_0;
CREATE TABLE lab_t_flash_grab_log_3 LIKE lab_t_flash_grab_log_0;
