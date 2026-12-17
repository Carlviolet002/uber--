package com.carl.mall.order.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * OP-3 Outbox 事务消息：与业务写入在同一事务落库，独立投递器扫描发送，保证"至少一次"。
 *
 * <p>分库分表模式下 t_outbox 与 t_order 同基因分片（route_slot），由 persistOrder
 * 在主事务内写入 → 一个物理连接原子落 t_order + t_outbox。
 * ⚠️ 分片表 id 已去 AUTO_INCREMENT（各分片自增会分裂），统一雪花 {@code ASSIGN_ID}。
 */
@Data
@TableName("t_outbox")
public class OutboxEvent {
    @com.baomidou.mybatisplus.annotation.TableField(updateStrategy = com.baomidou.mybatisplus.annotation.FieldStrategy.NEVER)
    private Integer routeSlot;
    private String orderNo;
    private LocalDateTime availableAt;
    private String claimId;
    private String traceId;


    @TableId(type = IdType.ASSIGN_ID)
    @com.fasterxml.jackson.databind.annotation.JsonSerialize(using = com.fasterxml.jackson.databind.ser.std.ToStringSerializer.class)
    private Long id;

    /** 分片键：与订单相同的 user_id 基因，保证事件与订单同片同库 */
    private Long userId;

    /** 事件类型 = MQ routingKey，如 order.created / order.timeout */
    private String eventType;

    /** 事件载荷（JSON 文本） */
    private String payload;

    /** 延迟投递分钟数（0 表示立即投递） */
    private Long delayMinutes;

    /** 状态：0=待投递 1=已投递 2=死信（重试超限） */
    private Integer status;

    /** 重试次数 */
    private Integer retryCount;

    private LocalDateTime createTime;

    private LocalDateTime sentTime;
}
