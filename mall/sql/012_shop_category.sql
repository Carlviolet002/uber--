-- ============================================================
-- 012_shop_category.sql  店铺品类扩展 + 金刚区分类店铺丰富
-- 目标：首页金刚区 9 个业务分类（美食/甜点饮品/超市便利/看病买药/
--       下午茶/拼好饭/跑腿代购/水果/大牌优惠）各有对应真实店铺。
-- 「更多」入口跳搜索页，无需店铺。
-- 幂等：列存在则不重复 ADD；店铺用 name 唯一性由人工保证（INSERT 前检查）。
-- 执行：mysql -h localhost -P 3306 -u mall -p mall_db --default-character-set=utf8mb4 < 012_shop_category.sql
-- ============================================================

-- 1) 幂等加列 category_name
SET @col = (SELECT COUNT(*) FROM information_schema.COLUMNS
            WHERE TABLE_SCHEMA = 'mall_db' AND TABLE_NAME = 't_shop' AND COLUMN_NAME = 'category_name');
SET @ddl = IF(@col = 0,
              'ALTER TABLE t_shop ADD COLUMN category_name VARCHAR(64) COMMENT ''店铺品类（金刚区分类）'' AFTER phone',
              'SELECT 1');
PREPARE stmt FROM @ddl;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 2) 原有 3 家种子店回填为「美食」
UPDATE t_shop SET category_name = '美食', update_time = NOW()
WHERE id IN (1, 2, 3) AND (category_name IS NULL OR category_name = '');

-- 3) 各分类新增店铺（每类 3 家，共 27 家）
-- 美食
INSERT INTO t_shop (name, address, lng, lat, phone, category_name, status) VALUES
('蜀香麻辣香锅', '郑州市中原区科学大道学子街口', 113.657, 34.764, '0371-66660004', '美食', 1),
('杨铭宇黄焖鸡米饭', '郑州市中原区科学大道与长椿路交叉口', 113.653, 34.765, '0371-66660005', '美食', 1),
('华莱士炸鸡汉堡', '郑州市中原区郑大东门美食广场', 113.662, 34.759, '0371-66660006', '美食', 1);

-- 甜点饮品
INSERT INTO t_shop (name, address, lng, lat, phone, category_name, status) VALUES
('沪上阿姨·鲜果茶', '郑州市中原区科学大道100号郑大东门', 113.660, 34.760, '0371-66660007', '甜点饮品', 1),
('蜜雪冰城', '郑州大学主校区商业街中段', 113.659, 34.762, '0371-66660008', '甜点饮品', 1),
('甜心烘焙坊', '郑州市中原区莲花街11号', 113.654, 34.767, '0371-66660009', '甜点饮品', 1);

-- 超市便利
INSERT INTO t_shop (name, address, lng, lat, phone, category_name, status) VALUES
('美宜佳便利店', '郑州大学主校区西门旁', 113.656, 34.767, '0371-66660010', '超市便利', 1),
('永辉超市', '郑州市中原区科学大道与西三环交叉口', 113.651, 34.761, '0371-66660011', '超市便利', 1),
('全家便利店', '郑州大学南门对面', 113.663, 34.757, '0371-66660012', '超市便利', 1);

-- 看病买药
INSERT INTO t_shop (name, address, lng, lat, phone, category_name, status) VALUES
('益丰大药房', '郑州市中原区科学大道与石楠路交叉口', 113.664, 34.763, '0371-66660013', '看病买药', 1),
('老百姓大药房', '郑州大学东门药房街', 113.661, 34.766, '0371-66660014', '看病买药', 1),
('同仁堂药店', '郑州市中原区金梭路8号', 113.658, 34.768, '0371-66660015', '看病买药', 1);

-- 下午茶
INSERT INTO t_shop (name, address, lng, lat, phone, category_name, status) VALUES
('午后时光咖啡馆', '郑州大学图书馆旁', 113.657, 34.766, '0371-66660016', '下午茶', 1),
('甜心下午茶', '郑州市中原区科学大道学子街', 113.660, 34.764, '0371-66660017', '下午茶', 1),
('DQ冰淇淋', '郑州大学商业街', 113.659, 34.761, '0371-66660018', '下午茶', 1);

-- 拼好饭
INSERT INTO t_shop (name, address, lng, lat, phone, category_name, status) VALUES
('拼好饭·黄焖鸡', '郑州大学新区食堂街', 113.655, 34.763, '0371-66660019', '拼好饭', 1),
('拼好饭·麻辣烫', '郑州大学东门快餐区', 113.662, 34.762, '0371-66660020', '拼好饭', 1),
('拼好饭·盖浇饭', '郑州市中原区科学大道小吃街', 113.658, 34.759, '0371-66660021', '拼好饭', 1);

-- 跑腿代购
INSERT INTO t_shop (name, address, lng, lat, phone, category_name, status) VALUES
('闪送跑腿服务站', '郑州大学主校区西门', 113.656, 34.765, '0371-66660022', '跑腿代购', 1),
('UU跑腿代购', '郑州市中原区科学大道', 113.663, 34.760, '0371-66660023', '跑腿代购', 1),
('校园代购小助手', '郑州大学校内创业园', 113.660, 34.767, '0371-66660024', '跑腿代购', 1);

-- 水果
INSERT INTO t_shop (name, address, lng, lat, phone, category_name, status) VALUES
('百果园鲜果', '郑州大学东门', 113.661, 34.765, '0371-66660025', '水果', 1),
('鲜果时光水果捞', '郑州市中原区科学大道商业街', 113.659, 34.758, '0371-66660026', '水果', 1),
('果然鲜水果店', '郑州大学南门', 113.664, 34.766, '0371-66660027', '水果', 1);

-- 大牌优惠
INSERT INTO t_shop (name, address, lng, lat, phone, category_name, status) VALUES
('肯德基', '郑州市中原区科学大道', 113.660, 34.763, '0371-66660028', '大牌优惠', 1),
('麦当劳', '郑州大学东门广场', 113.662, 34.764, '0371-66660029', '大牌优惠', 1),
('星巴克', '郑州市中原区莲花街', 113.654, 34.762, '0371-66660030', '大牌优惠', 1);

-- 4) 校验
SELECT category_name, COUNT(*) AS cnt FROM t_shop WHERE deleted = 0 GROUP BY category_name ORDER BY category_name;
