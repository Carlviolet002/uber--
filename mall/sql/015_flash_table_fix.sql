-- ============================================================
-- 015_flash_table_fix.sql  神抢手 real 库表结构迁移修复
-- 问题：real 库 t_flash_activity/item/stock 是早期 1.0 遗留结构，
--       与实体 / 011_flash.sql / mock(H2) schema 三处错配；
--       011 用 CREATE TABLE IF NOT EXISTS，旧表存在导致正确结构从未生效。
--       报名页查 t_flash_activity.cover → Unknown column 'cover' → 500。
-- 方案：备份旧表 → 按 011 定义重建 4 张表 → 幂等补 t_order 秒杀溯源列。
-- 数据：旧表 4 活动/4 项/4 库存均为演示数据，不迁移；备份表保留可回溯。
-- 执行：mysql -h localhost -P 3306 -u mall -p mall_db --default-character-set=utf8mb4 < 015_flash_table_fix.sql
-- ⚠️ 含 DROP TABLE，执行前确认已备份（脚本内自带备份步骤）。
-- ============================================================

-- 1) 备份旧表（保留原始结构+数据，可回溯）
DROP TABLE IF EXISTS t_flash_activity_bak_20261117;
CREATE TABLE t_flash_activity_bak_20261117 AS SELECT * FROM t_flash_activity;
DROP TABLE IF EXISTS t_flash_item_bak_20261117;
CREATE TABLE t_flash_item_bak_20261117 AS SELECT * FROM t_flash_item;
DROP TABLE IF EXISTS t_flash_stock_bak_20261117;
CREATE TABLE t_flash_stock_bak_20261117 AS SELECT * FROM t_flash_stock;

-- 2) 重建为 011 定义（与实体字段一一对应）
DROP TABLE IF EXISTS t_flash_activity;
CREATE TABLE t_flash_activity (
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

DROP TABLE IF EXISTS t_flash_item;
CREATE TABLE t_flash_item (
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

DROP TABLE IF EXISTS t_flash_stock;
CREATE TABLE t_flash_stock (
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

DROP TABLE IF EXISTS t_flash_grab_log;
CREATE TABLE t_flash_grab_log (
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

-- 3) 幂等补 t_order 秒杀溯源列（011 末尾的 ALTER 可能未执行）
SET @c1 = (SELECT COUNT(*) FROM information_schema.COLUMNS
           WHERE TABLE_SCHEMA='mall_db' AND TABLE_NAME='t_order' AND COLUMN_NAME='activity_item_id');
SET @ddl = IF(@c1=0, 'ALTER TABLE t_order ADD COLUMN activity_item_id BIGINT COMMENT ''神抢手活动项ID(非秒杀单为NULL)''', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @c2 = (SELECT COUNT(*) FROM information_schema.COLUMNS
           WHERE TABLE_SCHEMA='mall_db' AND TABLE_NAME='t_order' AND COLUMN_NAME='flash_price');
SET @ddl = IF(@c2=0, 'ALTER TABLE t_order ADD COLUMN flash_price DECIMAL(10,2) COMMENT ''秒杀快照价(非秒杀单为NULL)''', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- 4) 校验：确认 cover 列已存在（报名页不再 500）
SELECT COLUMN_NAME FROM information_schema.COLUMNS
WHERE TABLE_SCHEMA='mall_db' AND TABLE_NAME='t_flash_activity'
  AND COLUMN_NAME IN ('cover','start_time','published_by','open_by')
ORDER BY COLUMN_NAME;
