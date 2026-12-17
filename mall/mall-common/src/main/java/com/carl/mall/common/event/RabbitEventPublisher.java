package com.carl.mall.common.event;

import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * RabbitMQ 事件发布（real 模式）
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "mall.mock.enabled", havingValue = "false")
@ConditionalOnClass(name = "org.springframework.amqp.rabbit.core.RabbitTemplate")
public class RabbitEventPublisher implements EventPublisher {

    private final RabbitTemplate rabbitTemplate;

    @Value("${mall.event.exchange:x.order}")
    private String exchange;

    /** 延迟交换机（D6-B）：x-delayed-message 类型，默认 x.order.delay */
    @Value("${mall.event.delayed-exchange:x.order.delay}")
    private String delayedExchange;

    public RabbitEventPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    @Value("${mall.event.confirm:false}")
    private boolean confirm;

    private void send(String target, String key, Object payload, long delayMs) {
        var correlation = confirm ? new org.springframework.amqp.rabbit.connection.CorrelationData() : null;
        rabbitTemplate.convertAndSend(target, key, payload, message -> {
            String trace = org.slf4j.MDC.get("tradeTrace");
            if (trace != null) message.getMessageProperties().setHeader("X-Trace-Id",trace);
            String eventId = org.slf4j.MDC.get("eventId");
            if (eventId != null) message.getMessageProperties().setMessageId(eventId);
            if (delayMs > 0) message.getMessageProperties().setDelayLong(delayMs);
            return message;
        }, correlation);
        if (!confirm) return;
        try {
            var ack = correlation.getFuture().get(5, java.util.concurrent.TimeUnit.SECONDS);
            if (!ack.isAck() || (delayMs == 0 && correlation.getReturned() != null)) {
                throw new IllegalStateException("MQ 未确认路由 " + key);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("MQ 等待中断", e);
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e) {
            throw new IllegalStateException("MQ 确认结果未知", e);
        }
    }

    @Override
    public void publish(String routingKey, Object payload) {
        send("flash.grab.success".equals(routingKey) ? "x.flash" : exchange, routingKey, payload, 0);
        log.info("[MQ] routingKey={} event={} trace={}", routingKey, org.slf4j.MDC.get("eventId"),
                org.slf4j.MDC.get("tradeTrace"));
    }

    @Override
    public void publishDelayed(String routingKey, Object payload, long delayMinutes) {
        long delayMs = delayMinutes * 60_000L;
        send(delayedExchange, routingKey, payload, delayMs);
        log.info("[MQ] delayed exchange={} routingKey={} delayMinutes={} event={}",
                delayedExchange, routingKey, delayMinutes, org.slf4j.MDC.get("eventId"));
    }
}
