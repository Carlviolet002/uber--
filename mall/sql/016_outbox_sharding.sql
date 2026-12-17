-- 016_outbox_sharding.sql — 三实例四库拓扑改造（2026-12-11）
-- 拓扑：3307(ds0, Docker) / 3308(ds1, Docker) = 订单/聊天/Outbox 分片库
--       3306(biz, 本机 MySQL) = 业务小表库（t_user/t_shop/t_dish/t_address/...）
-- 核心：t_outbox 与 t_order 同基因分片（user_id % 2），persistOrder 主事务内
--       一个物理连接原子写 t_order + t_outbox（OP-3 原子性恢复）。
--
-- 执行顺序：
--   ① 本机 3306：执行下面的 ALTER（兼容非分片 real / 兜底直连模式）
--   ② 3308 Docker 实例：建库建用户后，从 3307 导出全部分片表结构导入（见迁移文档）
--   ③ 3307 / 3308：执行本文件中的 t_outbox_0 / t_outbox_1 建表语句
--
-- mysql -h127.0.0.1 -P3306 -umall -pmall@123 mall_db < sql/016_outbox_sharding.sql   （只执行第 1 段）
-- mysql -h127.0.0.1 -P3307 -umall -pmall@123 mall_db < sql/016_outbox_sharding.sql   （只执行第 2 段）
-- mysql -h127.0.0.1 -P3308 -umall -pmall@123 mall_db < sql/016_outbox_sharding.sql   （只执行第 2 段）

-- ================= 第 1 段：3306 业务库 =================
-- 旧 t_outbox 单表保留为历史（70 万行全部 status=1 已投递，不再迁移）；
-- 加 user_id 列使非分片 real 模式（entity 新增字段）不报 Unknown column。
ALTER TABLE t_outbox
  ADD COLUMN user_id BIGINT NULL AFTER id,
  MODIFY id BIGINT NOT NULL COMMENT '雪花ID（新写入），历史行为自增ID';

-- ================= 第 2 段：3307(ds0) / 3308(ds1) 分片库 =================
CREATE TABLE IF NOT EXISTS t_outbox_0 (
  id BIGINT NOT NULL PRIMARY KEY COMMENT '雪花ID（分片表无自增）',
  user_id BIGINT NOT NULL COMMENT '分片键：user_id % 2，与订单同片',
  event_type VARCHAR(64) NOT NULL COMMENT '事件类型=MQ routingKey',
  payload TEXT NOT NULL COMMENT '事件载荷(JSON)',
  delay_minutes BIGINT DEFAULT 0 COMMENT '延迟投递分钟数(0=立即)',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0待投递/1已投递/2死信',
  retry_count INT NOT NULL DEFAULT 0 COMMENT '重试次数',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  sent_time DATETIME NULL,
  KEY idx_outbox_status (status, id),
  KEY idx_outbox_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Outbox 事务消息分片0';

CREATE TABLE IF NOT EXISTS t_outbox_1 (
  id BIGINT NOT NULL PRIMARY KEY COMMENT '雪花ID（分片表无自增）',
  user_id BIGINT NOT NULL COMMENT '分片键：user_id % 2，与订单同片',
  event_type VARCHAR(64) NOT NULL COMMENT '事件类型=MQ routingKey',
  payload TEXT NOT NULL COMMENT '事件载荷(JSON)',
  delay_minutes BIGINT DEFAULT 0 COMMENT '延迟投递分钟数(0=立即)',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0待投递/1已投递/2死信',
  retry_count INT NOT NULL DEFAULT 0 COMMENT '重试次数',
  create_time DATETIME DEFAULT CURRENT_TIMESTAMP,
  sent_time DATETIME NULL,
  KEY idx_outbox_status (status, id),
  KEY idx_outbox_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Outbox 事务消息分片1';
