package com.carl.mall.order.event;

import com.carl.mall.order.config.OrderAsyncConfig;
import com.carl.mall.order.service.OrderService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * 订单创建成功后的辅助动作监听器（AFTER_COMMIT）。
 *
 * <p>设计要点：
 * <ul>
 *   <li>{@code @TransactionalEventListener(phase = AFTER_COMMIT)} 保证回调在订单主事务提交后执行，
 *       此时主事务持有的 JDBC 连接已归还连接池；回调里再开新事务写状态日志/outbox，
 *       不再发生「主事务占连接 + REQUIRES_NEW 嵌套借连接」的连接池自锁死锁。</li>
 *   <li>辅助动作失败仅 warn，不影响已提交的订单（与改造前语义一致）。</li>
 *   <li>{@code @Async} 异步执行：辅助写脱离 Tomcat 请求线程，请求线程在主事务提交、连接归还后
 *       立即返回。否则 100 并发下请求线程仍在监听器里同步借连接做辅助写，与后来请求的主事务
 *       继续争抢连接池，池子照样耗尽（12-09 12:42 压测实测）。</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OrderCreatedAfterCommitListener {

    private final OrderService orderService;

    @Async(OrderAsyncConfig.ORDER_EVENT_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onOrderCreated(OrderCreatedEvent event) {
        // 1. 状态日志（改造前：self.writeStatusLogNewTx，REQUIRES_NEW）
        try {
            orderService.writeStatusLogNewTx(event.getOrderId(), event.getFromStatus(),
                    event.getToStatus(), event.getOperatorType(), event.getUserId());
        } catch (Exception e) {
            log.warn("[AFTER_COMMIT] 状态日志写入失败（不影响订单成立）orderNo={} err={}",
                    event.getOrderNo(), e.toString());
        }

        // 2. Outbox 事件登记（改造前：registerOrderEvents → self.enqueueOutboxNewTx，REQUIRES_NEW）
        try {
            // 经 orderService 的 REQUIRES_NEW 方法调用，确保 outbox 登记在独立事务内执行。
            // AFTER_COMMIT 阶段原事务已结束、连接已归还，此处新开事务不再与主事务竞争连接。
            // 自提单不登记 order.created —— 从源头保证它不会进入派单池被指派给骑手
            if (!event.isPickup()) {
                orderService.enqueueOutboxNewTx("order.created", event.getOrderTask(), 0L);
            }
            // D6-B 延迟关单：mqTimeout 开启时登记延迟投递事件
            if (event.isMqTimeoutEnabled()) {
                orderService.enqueueOutboxNewTx("order.timeout", event.getOrderNo(), event.getPayTimeoutMinutes());
            }
        } catch (Exception e) {
            log.warn("[AFTER_COMMIT] outbox 事件登记失败（不影响订单成立）orderNo={} err={}",
                    event.getOrderNo(), e.toString());
        }
    }
}
