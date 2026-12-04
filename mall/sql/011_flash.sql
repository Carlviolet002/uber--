-- 神抢手 2.0（生产级真实数据）
-- 执行：mysql -u mall -p mall_db < mall/sql/011_flash.sql

CREATE TABLE IF NOT EXISTS t_flash_activity (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  title         VARCHAR(64)  NOT NULL COMMENT '活动标题',
  cover         VARCHAR(255) COMMENT '封面图',
  status        TINYINT NOT NULL DEFAULT 0 COMMENT '0草稿/1已发布/2进行中/3已结束/4已结算',
  start_time    DATETIME COMMENT '开抢时间',
  end_time      DATETIME COMMENT '结束时间',
  published_by  BIGINT COMMENT '发布人(admin id)',
  open_by       BIGINT COMMENT '开启人(admin id)',
  create_time   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  deleted       TINYINT  NOT NULL DEFAULT 0
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='神抢手活动';

CREATE TABLE IF NOT EXISTS t_flash_item (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  activity_id   BIGINT NOT NULL COMMENT '活动ID',
  shop_id       BIGINT NOT NULL COMMENT '商家ID',
  dish_id       BIGINT NOT NULL COMMENT '真实菜品ID → t_dish',
  dish_name     VARCHAR(64) COMMENT '菜品名快照',
  origin_price  DECIMAL(10,2) COMMENT '原价快照',
  flash_price   DECIMAL(10,2) NOT NULL COMMENT '秒杀价(商家真实设定)',
  per_limit     INT NOT NULL DEFAULT 1 COMMENT '单人限购',
  status        TINYINT NOT NULL DEFAULT 0 COMMENT '0待审/1已上架/2下架',
  audit_by      BIGINT COMMENT '审核人(admin id)',
  create_time   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  INDEX idx_activity (activity_id),
  INDEX idx_shop (shop_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='神抢手活动项(配置)';

CREATE TABLE IF NOT EXISTS t_flash_stock (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  item_id       BIGINT NOT NULL COMMENT '活动项ID → t_flash_item',
  total         INT NOT NULL COMMENT '真实可售总数(商家报名时填写)',
  available     INT NOT NULL DEFAULT 0 COMMENT '当前可用(=total-sold,预热后生效)',
  sold          INT NOT NULL DEFAULT 0 COMMENT '已售',
  version       BIGINT NOT NULL DEFAULT 0 COMMENT '乐观锁',
  create_time   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  UNIQUE KEY uk_item (item_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='神抢手库存账本';

CREATE TABLE IF NOT EXISTS t_flash_grab_log (
  id            BIGINT AUTO_INCREMENT PRIMARY KEY,
  user_id       BIGINT NOT NULL,
  idempotent_key VARCHAR(64) NOT NULL,
  item_id       BIGINT NOT NULL,
  num           INT NOT NULL,
  order_no      VARCHAR(32) COMMENT '成功落单后的订单号',
  status        TINYINT NOT NULL DEFAULT 0 COMMENT '0受理/1成功/2失败',
  create_time   DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_user_key (user_id, idempotent_key),
  INDEX idx_item (item_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='神抢手抢购去重/流水';

-- t_order 补秒杀溯源字段
ALTER TABLE t_order ADD COLUMN activity_item_id BIGINT COMMENT '神抢手活动项ID(非秒杀单为NULL)';
ALTER TABLE t_order ADD COLUMN flash_price      DECIMAL(10,2) COMMENT '秒杀快照价(非秒杀单为NULL)';
