-- mall-chat H2 schema（mock 模式，MODE=MySQL）
-- 一单一群：USER/SHOP/RIDER 在同一个订单群里收发消息
CREATE TABLE IF NOT EXISTS t_chat_session (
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
CREATE TABLE IF NOT EXISTS t_chat_session_member (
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
CREATE TABLE IF NOT EXISTS t_chat_message (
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
