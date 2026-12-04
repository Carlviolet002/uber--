-- 011: 聊天模块（用户↔商家 / 用户↔骑手，会话绑定订单）
-- 会话派生键：order_id + peer_type（SHOP | RIDER），单订单与某对端仅一个会话。
-- 执行位置：mall_db（订单库，与 t_order 同库，便于 JOIN / 事务）
--   mysql -h<host> -u<user> -p<pass> mall_db < sql/011_chat.sql

CREATE TABLE IF NOT EXISTS t_chat_session (
  id          BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
  order_id    BIGINT       NOT NULL COMMENT '订单ID（与 t_order.id 一致）',
  peer_type   VARCHAR(8)   NOT NULL COMMENT '对端类型 SHOP|RIDER',
  user_id     BIGINT       NOT NULL COMMENT '下单用户ID',
  peer_id     BIGINT       NOT NULL COMMENT '商家ID 或 骑手ID',
  last_msg    VARCHAR(512) NULL     COMMENT '会话列表预览（最新一条消息）',
  last_time   DATETIME     NULL     COMMENT '最新消息时间',
  create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_order_peer (order_id, peer_type),
  KEY idx_user (user_id),
  KEY idx_peer (peer_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='聊天会话（绑定订单）';

CREATE TABLE IF NOT EXISTS t_chat_message (
  id          BIGINT       NOT NULL AUTO_INCREMENT PRIMARY KEY,
  session_id  BIGINT       NOT NULL COMMENT '会话ID',
  sender_id   BIGINT       NOT NULL COMMENT '发送方身份ID（用户=user.userId / 商家=order.shopId / 骑手=order.riderId）',
  receiver_id BIGINT       NOT NULL COMMENT '接收方身份ID',
  msg_type    VARCHAR(8)   NOT NULL COMMENT 'TEXT|IMAGE|LOCATION|ORDER_CARD|SYSTEM',
  content     TEXT         NOT NULL COMMENT '文本 / 图片URL / 位置JSON / 订单卡片JSON',
  is_read     TINYINT      NOT NULL DEFAULT 0 COMMENT '0 未读 / 1 已读',
  create_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_session_time (session_id, id),
  KEY idx_receiver_read (receiver_id, is_read)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='聊天消息';
