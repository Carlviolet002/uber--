-- Only for a freshly initialized acceptance schema with the four demo accounts.
START TRANSACTION;
UPDATE t_dispatch_config SET cfg_value='manual' WHERE cfg_key='dispatch.mode';
UPDATE t_shop s JOIN t_user u ON u.username='shop1'
SET s.owner_user_id=u.id WHERE s.owner_user_id=3 AND s.id IN (1,2,3);
INSERT INTO t_rider(id,name,phone,status,current_lng,current_lat,capacity)
SELECT id,'Test Rider','13800138004',0,113.66,34.762,3 FROM t_user u
WHERE username='rider1' AND NOT EXISTS(SELECT 1 FROM t_rider r WHERE r.id=u.id);
INSERT INTO t_user(id,username,password,nickname,role,roles)
SELECT n,CONCAT('review_',n),password,CONCAT('review ',n),'USER',1
FROM t_user JOIN (SELECT 90000 n UNION ALL SELECT 90001 UNION ALL SELECT 90002 UNION ALL SELECT 90003) ids
WHERE username='user1' AND NOT EXISTS (SELECT 1 FROM t_user old WHERE old.id=n);
INSERT INTO t_address(user_id,receiver_name,receiver_phone,lng,lat,detail,is_default)
SELECT u.id,u.nickname,a.receiver_phone,a.lng,a.lat,a.detail,1 FROM t_user u
JOIN t_user seed ON seed.username='user1' JOIN t_address a ON a.user_id=seed.id AND a.is_default=1
WHERE u.id BETWEEN 90000 AND 90003 AND u.username=CONCAT('review_',u.id)
AND NOT EXISTS(SELECT 1 FROM t_address old WHERE old.user_id=u.id);
COMMIT;
