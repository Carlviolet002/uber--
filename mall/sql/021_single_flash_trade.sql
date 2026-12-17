-- 3309 mall_db only. Empty targets required. No DROP, ALTER or data copy.
-- Run deploy/biz-init.sql first on a fresh mall_db. Ordinary and flash orders share these tables.
USE mall_db;
CREATE TABLE t_order (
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
CREATE INDEX idx_order_user ON t_order (user_id);
CREATE INDEX idx_order_shop ON t_order (shop_id);
CREATE INDEX idx_order_rider ON t_order (rider_id);
CREATE INDEX idx_order_status ON t_order (status);
CREATE INDEX idx_order_created ON t_order (created_at);
CREATE TABLE t_order_detail (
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
CREATE INDEX idx_detail_order ON t_order_detail (order_id);
CREATE INDEX idx_detail_user ON t_order_detail (user_id);
CREATE TABLE t_order_status_log (
    route_slot INT NOT NULL,
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL,
  from_status TINYINT,
  to_status TINYINT NOT NULL,
  operator_type VARCHAR(16) NOT NULL,
  operator_id BIGINT,
  time DATETIME DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE INDEX idx_log_order ON t_order_status_log (order_id);
CREATE TABLE t_payment_mock (
    route_slot INT NOT NULL,
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_no VARCHAR(32) NOT NULL,
  trade_no VARCHAR(64) NOT NULL,
  pay_amount DECIMAL(10,2) NOT NULL,
  callback_time DATETIME DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
CREATE TABLE t_outbox (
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
CREATE INDEX idx_outbox_status ON t_outbox (status, id);
CREATE INDEX idx_event_order ON t_outbox (order_no);
CREATE TABLE t_flash_grab_log (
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
CREATE INDEX idx_grab_balance ON t_flash_grab_log (item_id, status, num);
