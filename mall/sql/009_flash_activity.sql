-- 009: 秒杀活动（神抢手真实链路）建表与订单扩展列
-- 执行位置：mall_db（real 模式单库，含 t_order / t_dish / t_shop）
--   mysql -h<host> -u<user> -p<pass> mall_db < sql/009_flash_activity.sql
-- 说明：
--   1) 只建表 + 加列，不含 INSERT；活动种子由 FlashSeedService 在启动时幂等播种（mock/real 共用）
--   2) t_order 两列可空，兼容存量订单（NULL = 普通订单），不影响既有 44 单
--   3) 库存真源只有 t_flash_stock.stock；Redis 只做判定权威，开抢后禁止重设绝对值
--   4) H2 mock 版见 mall-order/src/main/resources/schema.sql（不用 COMMENT / ENGINE）

ALTER TABLE t_order
    ADD COLUMN activity_id BIGINT NULL COMMENT '秒杀活动ID，NULL=普通订单',
    ADD COLUMN flash_price DECIMAL(10,2) NULL COMMENT '秒杀成交价快照，落单时按此价',
    ADD INDEX idx_order_activity (activity_id);

CREATE TABLE IF NOT EXISTS t_flash_activity (
  id BIGINT PRIMARY KEY COMMENT '活动ID',
  round INT NOT NULL DEFAULT 1 COMMENT '场次号，Redis key 隔离用，避免清 key',
  shop_id BIGINT NOT NULL COMMENT '商家ID',
  dish_id BIGINT NOT NULL COMMENT '秒杀菜品ID',
  flash_price DECIMAL(10,2) NOT NULL COMMENT '秒杀价',
  origin_price DECIMAL(10,2) NOT NULL COMMENT '原价（展示用）',
  limit_per_user INT NOT NULL DEFAULT 1 COMMENT '单用户限购',
  start_at DATETIME NOT NULL COMMENT '开抢时间',
  end_at DATETIME NOT NULL COMMENT '结束时间',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0未发布/1已发布/2预热中/3进行中/4已结束',
  preload_version INT NOT NULL DEFAULT 0 COMMENT '预热版本，运营改库存时按差值调整而非重设',
  enabled TINYINT NOT NULL DEFAULT 1 COMMENT '活动开关',
  deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  INDEX idx_flash_status_start_end (status, start_at, end_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='秒杀活动元信息（不含库存）';

CREATE TABLE IF NOT EXISTS t_flash_stock (
  activity_id BIGINT PRIMARY KEY COMMENT '活动ID',
  stock INT NOT NULL COMMENT '库存唯一真源；消费者用 WHERE stock>0 条件扣减兜底',
  version INT NOT NULL DEFAULT 0 COMMENT '乐观锁版本号',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='秒杀库存账务表';
