package com.carl.mall.order.flash;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.carl.mall.common.cache.CacheService;
import com.carl.mall.order.flash.config.FlashProperties;
import com.carl.mall.order.entity.Order;
import com.carl.mall.order.flash.entity.FlashItem;
import com.carl.mall.order.flash.mapper.FlashItemMapper;
import com.carl.mall.order.flash.mapper.FlashStockMapper;
import com.carl.mall.order.mapper.OrderMapper;
import com.carl.mall.order.service.OrderService;
import com.carl.mall.order.ws.OrderWsHandler;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;

/**
 * 阶段 3 核心：把「抢购资格」变成「订单」。
 * 纯 Service，real 由 FlashOrderConsumer 调用，mock 由 MockFlashProcessor 本地调用，双模共用。
 *
 * <p>五步：DB 幂等 → DB 条件扣减 → 按 item 快照价落单 → 结果 SUCCESS → WS 推送。
 * 任一步失败都回补 Redis + DB 库存并撤销限购，结果置 FAILED。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FlashOrderProcessor {

    private final FlashItemMapper itemMapper;
    private final FlashStockMapper stockMapper;
    private final FlashInventory inventory;
    private final CacheService cacheService;
    private final FlashProperties props;
    private final OrderService orderService;
    private final OrderMapper orderMapper;

    public void process(Map<String, Object> p) {
        String txId = str(p.get("txId"));
        Long itemId = num(p.get("itemId"));
        Long userId = num(p.get("userId"));
        Long addressId = p.get("addressId") == null ? null : num(p.get("addressId"));
        int round = p.get("round") == null ? 1 : num(p.get("round")).intValue();
        if (txId == null || itemId == null || userId == null) return;

        // 1) DB 幂等：uniq_token 已存在说明落单成功过（MQ 至少一次投递）
        String uniq = "idempotent:" + txId;
        Long exists = orderMapper.selectCount(new LambdaQueryWrapper<Order>()
                .eq(Order::getUniqToken, uniq));
        if (exists != null && exists > 0) {
            setResult(txId, "SUCCESS");
            log.info("[flash] 重复投递跳过 txId={}", txId);
            return;
        }

        // 2) DB 条件扣减兜底 Redis；affected=0 说明配额已空
        int affected = stockMapper.decr(itemId);
        if (affected == 0) {
            rollback(itemId, round, txId, userId, "DB 配额已空");
            return;
        }

        try {
            FlashItem item = itemMapper.selectById(itemId);
            if (item == null) {
                rollback(itemId, round, txId, userId, "报名项不存在");
                return;
            }
            // 3) 价格只从 DB 读，payload 里没有价格字段
            Map<String, Object> r = orderService.createFlashOrder(userId, item, addressId, txId);
            // 4) 先写权威结果，再推 WS（顺序不能反：WS 只是加速通知）
            setResult(txId, "SUCCESS");
            push(userId, txId, "SUCCESS", itemId, r.get("orderNo"));
            log.info("[flash] 落单成功 txId={} orderNo={}", txId, r.get("orderNo"));
        } catch (Exception e) {
            log.warn("[flash] 落单失败 txId={} err={}", txId, e.getMessage());
            rollback(itemId, round, txId, userId, e.getMessage());
        }
    }

    private void rollback(Long itemId, int round, String txId, Long userId, String reason) {
        try {
            stockMapper.incr(itemId);
            inventory.refund(itemId, round, txId); // 条件 Lua，重复回补不会多加库存
        } catch (Exception e) {
            log.warn("[flash] 回补异常 itemId={} err={}", itemId, e.getMessage());
        }
        setResult(txId, "FAILED");
        push(userId, txId, "FAILED", itemId, null);
        log.info("[flash] 资格已回补 txId={} reason={}", txId, reason);
    }

    private void setResult(String txId, String status) {
        cacheService.set(props.getRedisPrefix() + "result:" + txId, status, props.getResultTtlSeconds());
    }

    private void push(Long userId, String txId, String status, Long itemId, Object orderNo) {
        Map<String, Object> msg = new HashMap<>();
        msg.put("type", "FLASH_RESULT");
        msg.put("txId", txId);
        msg.put("status", status);
        msg.put("itemId", itemId);
        if (orderNo != null) msg.put("orderNo", orderNo);
        OrderWsHandler.pushToUser(userId, msg);
    }

    private String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private Long num(Object o) {
        return o == null ? null : Long.valueOf(String.valueOf(o));
    }
}
