-- ============================================================
-- 013_chat_group.sql  聊天模块：一单一群（三方群聊）改造
-- USER / SHOP / RIDER 同在一个订单群里收发消息。
-- 群成员未读采用「成员已读游标 last_read_message_id」：
--   未读数 = 群内 id > 游标 且 发送者不是自己的消息数；
--   相比每消息×成员写一行 is_read，避免笛卡尔积膨胀，语义等价。
-- 幂等：全部 DDL 先查 information_schema 再动态执行，可重复跑。
-- 执行：mysql -h localhost -P 3306 -u mall -p mall_db --default-character-set=utf8mb4 < 013_chat_group.sql
-- ============================================================

-- 1) t_chat_session：废弃 (order_id, peer_type) 唯一键，改一单一群
SET @idx = (SELECT COUNT(*) FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA='mall_db' AND TABLE_NAME='t_chat_session' AND INDEX_NAME='uk_order_peer');
SET @ddl = IF(@idx>0, 'ALTER TABLE t_chat_session DROP INDEX uk_order_peer', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @idx = (SELECT COUNT(*) FROM information_schema.STATISTICS
            WHERE TABLE_SCHEMA='mall_db' AND TABLE_NAME='t_chat_session' AND INDEX_NAME='idx_order_group');
SET @ddl = IF(@idx=0, 'ALTER TABLE t_chat_session ADD INDEX idx_order_group (order_id)', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- peer_type 语义降级为 GROUP（保留列兼容历史）；peer_id 不再表示单一对端
SET @col = (SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA='mall_db' AND TABLE_NAME='t_chat_session' AND COLUMN_NAME='peer_type');
SET @ddl = IF(@col>0, 'ALTER TABLE t_chat_session MODIFY COLUMN peer_type VARCHAR(8) NOT NULL DEFAULT ''GROUP'' COMMENT ''会话类型：GROUP（历史值 SHOP/RIDER 兼容）''', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- 2) 群成员表（role + identity_id 唯一定位一个成员）
CREATE TABLE IF NOT EXISTS t_chat_session_member (
  id                   BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
  session_id           BIGINT NOT NULL COMMENT '会话ID',
  role                 VARCHAR(8) NOT NULL COMMENT 'USER|SHOP|RIDER',
  identity_id          BIGINT NOT NULL COMMENT '聊天身份ID：USER=userId / SHOP=shopId / RIDER=riderId',
  last_read_message_id BIGINT NOT NULL DEFAULT 0 COMMENT '已读游标：已读到该会话的最大消息ID',
  join_time            DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_chat_member (session_id, role, identity_id),
  KEY idx_chat_member_identity (role, identity_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单群聊成员';

-- 3) 消息表加发送者角色（USER/SHOP/RIDER 的 id 可能撞号，必须带 role 才能区分）
SET @col = (SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA='mall_db' AND TABLE_NAME='t_chat_message' AND COLUMN_NAME='sender_role');
SET @ddl = IF(@col=0, 'ALTER TABLE t_chat_message ADD COLUMN sender_role VARCHAR(8) NOT NULL DEFAULT ''USER'' COMMENT ''发送方角色 USER|SHOP|RIDER'' AFTER sender_id', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- 4) 历史会话补成员：下单用户 + 原对端（按历史 peer_type 解释 peer_id）
--    历史消息的 sender_role 默认 USER（迁移前以用户发言为主），不影响新消息。
INSERT INTO t_chat_session_member (session_id, role, identity_id, last_read_message_id)
SELECT s.id, 'USER', s.user_id,
       COALESCE((SELECT MAX(m.id) FROM t_chat_message m WHERE m.session_id=s.id), 0)
FROM t_chat_session s
WHERE NOT EXISTS (SELECT 1 FROM t_chat_session_member mm
                  WHERE mm.session_id=s.id AND mm.role='USER' AND mm.identity_id=s.user_id);

INSERT INTO t_chat_session_member (session_id, role, identity_id, last_read_message_id)
SELECT s.id, CASE WHEN UPPER(s.peer_type)='RIDER' THEN 'RIDER' ELSE 'SHOP' END, s.peer_id,
       COALESCE((SELECT MAX(m.id) FROM t_chat_message m WHERE m.session_id=s.id), 0)
FROM t_chat_session s
WHERE s.peer_id IS NOT NULL AND s.peer_id > 0
  AND NOT EXISTS (SELECT 1 FROM t_chat_session_member mm
                  WHERE mm.session_id=s.id AND mm.identity_id=s.peer_id);

-- 5) 校验
SELECT 'session' AS tbl, COUNT(*) AS cnt FROM t_chat_session
UNION ALL SELECT 'member', COUNT(*) FROM t_chat_session_member
UNION ALL SELECT 'message', COUNT(*) FROM t_chat_message;
