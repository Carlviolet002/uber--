-- 010: 神抢手「平台活动 1 : N 商家报名项」模型修正
-- 执行位置：mall_db（real 模式单库）
--   mysql -h<host> -u<user> -p<pass> mall_db < sql/010_flash_item.sql
-- 背景：009 把商品信息放在活动表，实际业务是「admin 创建并开启活动，商家报名提交商品」。
--      因此商品信息下沉到 t_flash_item，库存/限购/Redis key 全部按 item 维度隔离。
-- 说明：009 刚执行、表内仅种子数据，DROP 冗余列无损；4 处 schema 同步见各文件。

-- 1) 活动表：加标题，status 语义重定义为可见性开关；商品列下沉
ALTER TABLE t_flash_activity
    ADD COLUMN title VARCHAR(64) NOT NULL DEFAULT '神抢手' COMMENT '活动名称',
    MODIFY COLUMN status TINYINT NOT NULL DEFAULT 0 COMMENT '0未开启/1已开启/2已结束',
    DROP COLUMN shop_id,
    DROP COLUMN dish_id,
    DROP COLUMN flash_price,
    DROP COLUMN origin_price,
    DROP COLUMN preload_version;

-- 2) 商家报名商品：一个活动下多个商家、每个商家可提交多个商品
CREATE TABLE IF NOT EXISTS t_flash_item (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '报名项ID=秒杀商品ID，进 Redis key',
  activity_id BIGINT NOT NULL COMMENT '所属平台活动',
  shop_id BIGINT NOT NULL COMMENT '商家ID（归属校验用）',
  dish_id BIGINT NOT NULL COMMENT '菜品ID',
  item_name VARCHAR(64) NOT NULL COMMENT '展示名，可填套餐名',
  origin_price DECIMAL(10,2) NOT NULL COMMENT '优惠前价（商家提交，后端校验）',
  flash_price DECIMAL(10,2) NOT NULL COMMENT '优惠后价（落单只认此值）',
  audit_status TINYINT NOT NULL DEFAULT 1 COMMENT '预留审核：1自动通过（当前不审核）',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '0草稿/1已生效/2已下架',
  deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  INDEX idx_item_activity_status (activity_id, status),
  INDEX idx_item_shop_activity (shop_id, activity_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='神抢手商家报名商品';

-- 3) 库存账务主键按 item 维度（库存真源仍只有这一份）
ALTER TABLE t_flash_stock
    CHANGE COLUMN activity_id item_id BIGINT NOT NULL COMMENT '报名项ID';

-- 4) 订单补报名项外键（activity_id / flash_price 已在 009 加入）
ALTER TABLE t_order
    ADD COLUMN flash_item_id BIGINT NULL COMMENT '秒杀报名项ID，NULL=普通订单';

-- 5) 清理 009 时期旧模型种子（4 行单活动，商品信息已下沉到 t_flash_item），
--    由新 FlashSeedService 重新播种「1 个已开启活动 + 3 个商家报名项」。
--    仅为演示种子，无真实业务数据。
DELETE FROM t_flash_stock;
DELETE FROM t_flash_activity;
