package com.carl.mall.order.flash.service.inventory;

/**
 * 神抢手库存抽象：real 走 Redis+Lua，mock 走内存
 */
public interface FlashInventory {

    /**
     * 原子抢购
     * @return 剩余库存(>=0) 成功；-1 库存不足；-2 超过限购；-3 活动未开启
     */
    long grab(long itemId, long userId, int num, int perLimit, boolean open);

    default long reserve(long item, long user, int num, int limit, long logId) {
        return grab(item, user, num, limit, true);
    }

    default void confirmed(long item, long user, int num, long logId) {}

    /** 回补库存与限购计数 */
    void refund(long itemId, long userId, int num);

    void refundOnce(long itemId, long userId, int num, String reference);

    /** 预热可用库存（开启活动时调用） */
    void warmup(long itemId, int available);

    /** 读可用库存，无则返回 null */
    Long getAvailable(long itemId);

    /** 标记活动项开启/关闭（影响 Lua 的 open 判断） */
    void markOpen(long itemId, boolean open);

    /** 活动项是否处于开启状态 */
    boolean isOpen(long itemId);
}
