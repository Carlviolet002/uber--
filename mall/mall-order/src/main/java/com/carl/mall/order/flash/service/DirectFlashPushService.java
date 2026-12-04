package com.carl.mall.order.flash.service;

import com.carl.mall.order.flash.dto.FlashOrderResult;
import com.carl.mall.order.flash.ws.FlashWsHandler;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.util.Map;

/**
 * mock 模式：直接推本地会话（单实例，无 Redis pub/sub）
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "mall.mock.enabled", havingValue = "true")
public class DirectFlashPushService implements FlashPushService {

    @Override
    public void pushResult(Long userId, FlashOrderResult result) {
        FlashWsHandler.pushToUser(userId, toMap(result));
    }

    @Override
    public void pushStock(Long itemId, Long remaining) {
        FlashWsHandler.pushToItem(itemId, Map.of("itemId", itemId, "stock", remaining));
    }

    private Map<String, Object> toMap(FlashOrderResult r) {
        return Map.of(
                "status", r.getStatus() == null ? "" : r.getStatus(),
                "itemId", r.getItemId() == null ? 0 : r.getItemId(),
                "userId", r.getUserId() == null ? 0 : r.getUserId(),
                "orderNo", r.getOrderNo() == null ? "" : r.getOrderNo(),
                "message", r.getMessage() == null ? "" : r.getMessage());
    }
}
