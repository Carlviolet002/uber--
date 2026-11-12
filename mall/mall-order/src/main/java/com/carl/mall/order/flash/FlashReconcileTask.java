package com.carl.mall.order.flash;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.carl.mall.order.entity.Order;
import com.carl.mall.order.flash.entity.FlashActivity;
import com.carl.mall.order.flash.mapper.FlashActivityMapper;
import com.carl.mall.order.flash.mapper.FlashStockMapper;
import com.carl.mall.order.mapper.OrderMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 阶段 4：超时关单 / 取消后的库存回补 + 定时对账。
 * 不侵入 OrderTimeoutService：由它把订单置 7(已取消)，本任务扫描后回补。
 * 幂等由 flash_refund.lua 的条件 HDEL 保证——只有资格记录被成功移除才加回库存。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FlashReconcileTask {

    private final OrderMapper orderMapper;
    private final FlashActivityMapper activityMapper;
    private final FlashStockMapper stockMapper;
    private final FlashInventory inventory;

    @Scheduled(fixedDelayString = "${mall.flash.reconcile-interval-ms:60000}",
            initialDelayString = "${mall.flash.reconcile-initial-delay-ms:10000}")
    public void reconcile() {
        List<Order> closed;
        try {
            closed = orderMapper.selectList(new LambdaQueryWrapper<Order>()
                    .eq(Order::getStatus, 7)
                    .isNotNull(Order::getActivityId)
                    .last("limit 100"));
        } catch (Exception e) {
            log.debug("[flash] 对账扫描跳过：{}", e.getMessage());
            return;
        }
        for (Order o : closed) {
            Long itemId = o.getFlashItemId();
            String uniq = o.getUniqToken();
            if (itemId == null || uniq == null || !uniq.startsWith("idempotent:")) continue;
            String txId = uniq.substring("idempotent:".length());
            FlashActivity a = activityMapper.selectById(o.getActivityId());
            int round = a == null || a.getRound() == null ? 1 : a.getRound();
            try {
                if (inventory.refund(itemId, round, txId)) {
                    stockMapper.incr(itemId);
                    log.info("[flash] 超时关单回补库存 orderNo={} itemId={}", o.getOrderNo(), itemId);
                }
            } catch (Exception e) {
                log.warn("[flash] 回补失败 orderNo={} err={}", o.getOrderNo(), e.getMessage());
            }
        }
    }
}
