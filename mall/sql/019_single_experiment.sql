-- 仅对隔离的单库基准环境执行一次，禁止用作正式三库迁移。
ALTER TABLE t_order ADD COLUMN route_slot INT NOT NULL DEFAULT 4;
ALTER TABLE t_order_detail ADD COLUMN route_slot INT NOT NULL DEFAULT 4;
ALTER TABLE t_order_status_log ADD COLUMN route_slot INT NOT NULL DEFAULT 4;
ALTER TABLE t_payment_mock ADD COLUMN route_slot INT NOT NULL DEFAULT 4;
ALTER TABLE t_outbox ADD COLUMN route_slot INT NOT NULL DEFAULT 4;
ALTER TABLE t_outbox ADD COLUMN order_no VARCHAR(32), ADD COLUMN available_at DATETIME, ADD COLUMN trace_id VARCHAR(36), ADD COLUMN claim_id VARCHAR(36);
UPDATE t_order SET route_slot=MOD(MOD(user_id,4)+4,4) WHERE activity_item_id IS NOT NULL;
UPDATE t_order_detail d JOIN t_order o ON d.order_id=o.id SET d.route_slot=o.route_slot;
UPDATE t_order_status_log l JOIN t_order o ON l.order_id=o.id SET l.route_slot=o.route_slot;
UPDATE t_payment_mock p JOIN t_order o ON p.order_no=o.order_no SET p.route_slot=o.route_slot;
