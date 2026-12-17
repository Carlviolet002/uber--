-- 仅供空白 Compose 卷使用。存量库禁止初始化。
CREATE TABLE t_user (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  username VARCHAR(32) NOT NULL UNIQUE,
  password VARCHAR(100) NOT NULL,
  nickname VARCHAR(32),
  phone VARCHAR(16),
  role VARCHAR(8) NOT NULL DEFAULT 'USER',
  roles BIGINT NOT NULL DEFAULT 1,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  deleted TINYINT NOT NULL DEFAULT 0
);
CREATE TABLE t_address (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT NOT NULL,
  receiver_name VARCHAR(32) NOT NULL,
  receiver_phone VARCHAR(16) NOT NULL,
  lng DOUBLE NOT NULL,
  lat DOUBLE NOT NULL,
  detail VARCHAR(255) NOT NULL,
  is_default TINYINT NOT NULL DEFAULT 0,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  deleted TINYINT NOT NULL DEFAULT 0
);
CREATE INDEX idx_address_user ON t_address (user_id);
CREATE TABLE t_shop (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(64) NOT NULL,
  address VARCHAR(255) NOT NULL,
  lng DOUBLE NOT NULL,
  lat DOUBLE NOT NULL,
  phone VARCHAR(16),
  category_name VARCHAR(64),
  status TINYINT NOT NULL DEFAULT 0,
  owner_user_id BIGINT,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  deleted TINYINT NOT NULL DEFAULT 0
);
CREATE TABLE t_category (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  shop_id BIGINT NOT NULL,
  name VARCHAR(64) NOT NULL,
  sort INT NOT NULL DEFAULT 0,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  deleted TINYINT NOT NULL DEFAULT 0
);
CREATE TABLE t_dish (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  shop_id BIGINT NOT NULL,
  category_id BIGINT NOT NULL,
  name VARCHAR(64) NOT NULL,
  price DECIMAL(10,2) NOT NULL,
  image VARCHAR(255),
  status TINYINT NOT NULL DEFAULT 0,
  sold_out TINYINT NOT NULL DEFAULT 0,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  deleted TINYINT NOT NULL DEFAULT 0
);
CREATE INDEX idx_category_shop ON t_category (shop_id);
CREATE INDEX idx_shop_id ON t_dish (shop_id);
CREATE INDEX idx_category_id ON t_dish (category_id);
CREATE TABLE t_rider (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  name VARCHAR(32) NOT NULL,
  phone VARCHAR(16) NOT NULL,
  status TINYINT NOT NULL DEFAULT 0,
  current_lng DOUBLE,
  current_lat DOUBLE,
  capacity INT NOT NULL DEFAULT 3,
  accept_count INT NOT NULL DEFAULT 0,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  deleted TINYINT NOT NULL DEFAULT 0
);
CREATE INDEX idx_rider_status ON t_rider (status);

CREATE TABLE t_dispatch_record (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL,
  batch_no VARCHAR(32) NOT NULL,
  strategy VARCHAR(8) NOT NULL,
  rider_id BIGINT,
  candidate_count INT NOT NULL,
  candidate_details LONGTEXT,
  decision_time_ms INT NOT NULL,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_record_order ON t_dispatch_record (order_id);
CREATE INDEX idx_record_batch ON t_dispatch_record (batch_no);
CREATE INDEX idx_record_strategy ON t_dispatch_record (strategy);

CREATE TABLE t_batch_stat (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  batch_no VARCHAR(32) NOT NULL,
  strategy VARCHAR(8) NOT NULL,
  order_count INT NOT NULL,
  rider_count INT NOT NULL,
  total_empty_distance DOUBLE,
  dispatch_time_ms INT NOT NULL,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE t_dispatch_config (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  cfg_key VARCHAR(64) NOT NULL UNIQUE,
  cfg_value VARCHAR(255) NOT NULL,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP
);

-- ============ 种子数据 ============
INSERT INTO t_dispatch_config (cfg_key, cfg_value)
SELECT 'dispatch.mode', 'auto'
WHERE NOT EXISTS (SELECT 1 FROM t_dispatch_config WHERE cfg_key = 'dispatch.mode');

INSERT INTO t_dispatch_config (cfg_key, cfg_value)
SELECT 'dispatch.assignAfterCook', 'false'
WHERE NOT EXISTS (SELECT 1 FROM t_dispatch_config WHERE cfg_key = 'dispatch.assignAfterCook');
-- mall-chat H2 schema（mock 模式，MODE=MySQL）
-- 一单一群：USER/SHOP/RIDER 在同一个订单群里收发消息
CREATE TABLE t_chat_session (
  id         BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_id   BIGINT       NOT NULL,
  peer_type  VARCHAR(8)   NOT NULL DEFAULT 'GROUP' COMMENT '会话类型：GROUP',
  user_id    BIGINT       NOT NULL COMMENT '下单用户ID',
  peer_id    BIGINT       NOT NULL DEFAULT 0 COMMENT '历史兼容字段（群聊不再表示单一对端）',
  last_msg   VARCHAR(512) NULL,
  last_time  DATETIME     NULL,
  create_time DATETIME     DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_session_order ON t_chat_session (order_id);
CREATE INDEX idx_session_user  ON t_chat_session (user_id);

-- 群成员：role + identity_id 唯一定位一个成员；last_read_message_id 为已读游标
CREATE TABLE t_chat_session_member (
  id                   BIGINT AUTO_INCREMENT PRIMARY KEY,
  session_id           BIGINT NOT NULL,
  role                 VARCHAR(8)   NOT NULL COMMENT 'USER|SHOP|RIDER',
  identity_id          BIGINT NOT NULL,
  last_read_message_id BIGINT NOT NULL DEFAULT 0,
  join_time            DATETIME     DEFAULT CURRENT_TIMESTAMP
);
CREATE UNIQUE INDEX uk_chat_member ON t_chat_session_member (session_id, role, identity_id);
CREATE INDEX idx_chat_member_identity ON t_chat_session_member (role, identity_id);

-- 消息：sender_role + sender_id 共同标识发送者（避免 USER/SHOP/RIDER 的 id 撞号）
CREATE TABLE t_chat_message (
  id          BIGINT AUTO_INCREMENT PRIMARY KEY,
  session_id  BIGINT       NOT NULL,
  sender_id   BIGINT       NOT NULL,
  sender_role VARCHAR(8)   NOT NULL DEFAULT 'USER',
  receiver_id BIGINT       NOT NULL DEFAULT 0 COMMENT '历史兼容字段（群聊不使用）',
  msg_type    VARCHAR(8)   NOT NULL COMMENT 'TEXT|IMAGE|LOCATION|ORDER_CARD|SYSTEM',
  content     TEXT         NOT NULL,
  is_read     TINYINT      DEFAULT 0 COMMENT '历史兼容字段',
  create_time DATETIME     DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_msg_session_time ON t_chat_message (session_id, id);
CREATE TABLE t_message (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  receiver_id BIGINT NOT NULL COMMENT '接收者账号ID（商家账号）',
  type VARCHAR(16) NOT NULL COMMENT '消息类型：ORDER_*（订单事件）',
  title VARCHAR(64) NOT NULL,
  content VARCHAR(255) NOT NULL,
  biz_no VARCHAR(64) COMMENT '关联业务单号（订单号）',
  is_read TINYINT NOT NULL DEFAULT 0,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  deleted TINYINT NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='站内消息表';
CREATE TABLE t_review (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  order_id BIGINT NOT NULL,
  order_no VARCHAR(32) NOT NULL,
  user_id BIGINT NOT NULL,
  shop_id BIGINT NOT NULL,
  rider_id BIGINT,
  shop_score_overall INT NOT NULL,
  shop_score_taste INT NOT NULL,
  shop_score_pack INT NOT NULL,
  rider_score_service INT NOT NULL,
  rider_score_speed INT NOT NULL,
  content VARCHAR(500),
  images VARCHAR(500),
  anonymous TINYINT DEFAULT 0,
  shop_reply VARCHAR(500),
  reply_time DATETIME,
  audit_status TINYINT DEFAULT 1,
  audit_time DATETIME,
  platform_reply VARCHAR(512),
  reply_by VARCHAR(16),
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_review_shop ON t_review (shop_id);
CREATE INDEX idx_review_order ON t_review (order_id);


CREATE TABLE t_flash_activity (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  title VARCHAR(64) NOT NULL,
  cover VARCHAR(255),
  status TINYINT NOT NULL DEFAULT 0,
  start_time DATETIME,
  end_time DATETIME,
  published_by BIGINT,
  open_by BIGINT,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  deleted TINYINT NOT NULL DEFAULT 0
);
CREATE TABLE t_flash_item (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  activity_id BIGINT NOT NULL,
  shop_id BIGINT NOT NULL,
  dish_id BIGINT NOT NULL,
  dish_name VARCHAR(64),
  origin_price DECIMAL(10,2),
  flash_price DECIMAL(10,2) NOT NULL,
  per_limit INT NOT NULL DEFAULT 1,
  status TINYINT NOT NULL DEFAULT 0,
  audit_by BIGINT,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE t_flash_stock (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  item_id BIGINT NOT NULL,
  total INT NOT NULL,
  available INT NOT NULL DEFAULT 0,
  sold INT NOT NULL DEFAULT 0,
  version BIGINT NOT NULL DEFAULT 0,
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_item (item_id)
);

CREATE UNIQUE INDEX uk_review_order ON t_review(order_id);
