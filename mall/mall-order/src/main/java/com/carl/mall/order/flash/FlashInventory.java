package com.carl.mall.order.flash;

import com.carl.mall.order.flash.entity.FlashActivity;
import com.carl.mall.order.flash.entity.FlashItem;

/**
 * 秒杀库存判定抽象：与项目已有 CacheService / GeoIndex 的 mock-real 双实现同一范式。
 *
 * <p>item 维度：库存、限购、Redis key 全部按报名项隔离，不同商家的商品互不干扰。
 * Redis 开抢后即为库存权威，只允许增减，禁止重设绝对值。</p>
 */
public interface FlashInventory {

    /** 预热：必须幂等，重复调用不得重置已抢库存 */
    void preload(FlashActivity activity, FlashItem item, int stock, long ttlSeconds);

    /**
     * 原子判定：时段（活动级）/ 限购 / 库存 / 扣减 / 记已抢（均按 item 级）。
     *
     * @return -1 未开始或未预热，-2 已结束，-3 已抢过，-4 已抢光，1 获得资格
     */
    long grab(long activityId, long itemId, int round, long userId, String txId);

    /** 剩余库存，null 表示尚未预热 */
    Integer remaining(long itemId, int round);

    /** 幂等回补：只有该 txId 的资格记录被成功移除才加回库存，返回是否真的回补了 */
    boolean refund(long itemId, int round, String txId);
}
