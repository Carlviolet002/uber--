package com.carl.mall.order.flash.service;

import com.carl.mall.order.flash.dto.FlashOrderResult;

import java.util.Map;

/**
 * 神抢手结果/库存推送抽象：
 * real 模式经 Redis pub/sub 广播（多实例），mock 模式直接推本地会话
 */
public interface FlashPushService {

    void pushResult(Long userId, FlashOrderResult result);

    void pushStock(Long itemId, Long remaining);
}
