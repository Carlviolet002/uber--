-- ============================================================
-- 广播表 DDL（t_chat_session / t_chat_session_member）
-- 广播表：ShardingSphere 对每个实例都执行建表和写入，避免跨片 JOIN。
-- 执行位置：两个 MySQL 实例各执行一次（结构相同）。
-- ⚠️ 主键必须由应用侧生成（雪花 ASSIGN_ID）：广播表同一行会写到 ds0 / ds1 两份，
--    若用 AUTO_INCREMENT，两实例各自计数会得到不同 id，导致 session_id 指向错乱。
-- ============================================================

CREATE TABLE IF NOT EXISTS t_chat_session (
  id BIGINT NOT NULL PRIMARY KEY COMMENT '雪花ID（应用侧生成，非自增）',
  order_id BIGINT NOT NULL COMMENT '订单ID（一单一群）',
  peer_type VARCHAR(8) NOT NULL DEFAULT 'GROUP' COMMENT '会话类型，群聊后降级 GROUP',
  user_id BIGINT NOT NULL COMMENT '下单用户ID',
  peer_id BIGINT NOT NULL DEFAULT 0 COMMENT '历史对端字段',
  last_msg VARCHAR(512),
  last_time DATETIME,
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_order_group (order_id),
  KEY idx_session_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='聊天会话（广播表）';

CREATE TABLE IF NOT EXISTS t_chat_session_member (
  id BIGINT NOT NULL PRIMARY KEY COMMENT '雪花ID（应用侧生成，非自增）',
  session_id BIGINT NOT NULL,
  role VARCHAR(8) NOT NULL COMMENT 'USER|SHOP|RIDER',
  identity_id BIGINT NOT NULL COMMENT 'USER=userId/SHOP=shopId/RIDER=riderId',
  last_read_message_id BIGINT NOT NULL DEFAULT 0 COMMENT '已读游标',
  join_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_chat_member (session_id, role, identity_id),
  KEY idx_chat_member_identity (role, identity_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单群聊成员（广播表）';
