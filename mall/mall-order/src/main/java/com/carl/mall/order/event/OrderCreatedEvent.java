package com.carl.mall.order.event;

import com.carl.mall.order.entity.Order;
import lombok.Data;

import java.io.Serializable;

/**
 * 订单创建成功事件（仅用于事务提交后的辅助动作）。
 *
 * <p>背景：原 persistOrder 主事务内通过 self 调用 writeStatusLogNewTx / enqueueOutboxNewTx
 * （均为 REQUIRES_NEW），主事务持有连接的同时嵌套开启新事务再借连接。高并发下 HikariCP
 * 默认 10 连接被主事务占满，嵌套事务借不到连接等待 30s，导致下单链路卡死（详见本地诊断文档）。
 *
 * <p>修复：辅助动作改由 {@link OrderCreatedAfterCommitListener} 在 AFTER_COMMIT 阶段执行，
 * 此时主事务已提交、连接已归还，新事务不再与主事务竞争连接。
 * 2026-12-11 再演进：outbox 登记挪回 persistOrder 主事务（t_outbox 与 t_order 同基因分片，
 * 单连接原子写两表，不再借第二个连接）；本事件现仅承载 AFTER_COMMIT 状态日志所需字段。
 */
@Data
public class OrderCreatedEvent implements Serializable {

    private Long orderId;
    private String orderNo;
    private Long userId;
    private Integer fromStatus;
    private Integer toStatus;
    private String operatorType;

    /** 是否自提单（自提单不登记 order.created 事件） */
    private boolean pickup;

    /** Outbox order.created 事件载荷（OrderTask），自提单为 null */
    private Object orderTask;

    /** 是否启用 MQ 延迟关单 */
    private boolean mqTimeoutEnabled;
    /** 延迟关单分钟数 */
    private int payTimeoutMinutes;

    public static OrderCreatedEvent of(Order order, Integer fromStatus, Integer toStatus,
                                       String operatorType, boolean pickup, Object orderTask,
                                       boolean mqTimeoutEnabled, int payTimeoutMinutes) {
        OrderCreatedEvent e = new OrderCreatedEvent();
        e.setOrderId(order.getId());
        e.setOrderNo(order.getOrderNo());
        e.setUserId(order.getUserId());
        e.setFromStatus(fromStatus);
        e.setToStatus(toStatus);
        e.setOperatorType(operatorType);
        e.setPickup(pickup);
        e.setOrderTask(orderTask);
        e.setMqTimeoutEnabled(mqTimeoutEnabled);
        e.setPayTimeoutMinutes(payTimeoutMinutes);
        return e;
    }
}
