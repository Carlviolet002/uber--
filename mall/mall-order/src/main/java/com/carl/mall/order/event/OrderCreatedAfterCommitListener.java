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
 *       此时主事务持有的 JDBC 连接已归还连接池；回调里再开新事务写状态日志，
 *       不再发生「主事务占连接 + REQUIRES_NEW 嵌套借连接」的连接池自锁死锁。
 *       （Outbox 登记已挪回主事务：t_outbox 与 t_order 同基因分片后无需第二个连接。）</li>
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
        // 状态日志（t_order_status_log 落 biz 业务库，与订单分片库不同库，只能独立事务，
        // 且失败不影响订单成立——语义与 outbox 不同）。
        //
        // Outbox 事件登记已挪回 persistOrder 主事务内（t_outbox 与 t_order 同基因分片后
        // 单连接即可原子写两张表，见 OrderService.persistOrder 注释），不再在此处登记。
        try {
            orderService.writeStatusLogNewTx(event.getOrderId(), event.getFromStatus(),
                    event.getToStatus(), event.getOperatorType(), event.getUserId());
        } catch (Exception e) {
            log.warn("[AFTER_COMMIT] 状态日志写入失败（不影响订单成立）orderNo={} err={}",
                    event.getOrderNo(), e.toString());
        }
    }
}
