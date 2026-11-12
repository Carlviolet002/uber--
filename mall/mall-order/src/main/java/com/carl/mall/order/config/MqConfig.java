package com.carl.mall.order.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RabbitMQ 声明（仅 real 模式生效）：
 * x.order 交换机，order.created -> q.dispatch.assign，order.paid -> q.shop.accept
 */
@Configuration
@ConditionalOnProperty(name = "mall.mock.enabled", havingValue = "false")
public class MqConfig {

    public static final String EXCHANGE_ORDER = "x.order";
    public static final String QUEUE_DISPATCH_ASSIGN = "q.dispatch.assign";
    public static final String QUEUE_SHOP_ACCEPT = "q.shop.accept";
    public static final String ROUTING_ORDER_CREATED = "order.created";
    public static final String ROUTING_ORDER_PAID = "order.paid";
    /** 秒杀资格队列：Outbox eventType=flash.grab 作为 routingKey 落到这里，阶段 3 加 Consumer 消费 */
    public static final String QUEUE_FLASH_ORDER = "q.flash.order";
    public static final String ROUTING_FLASH_GRAB = "flash.grab";

    @Bean
    public TopicExchange orderExchange() {
        return new TopicExchange(EXCHANGE_ORDER);
    }

    @Bean
    public Queue dispatchAssignQueue() {
        return new Queue(QUEUE_DISPATCH_ASSIGN);
    }

    @Bean
    public Queue shopAcceptQueue() {
        return new Queue(QUEUE_SHOP_ACCEPT);
    }

    @Bean
    public Binding dispatchAssignBinding() {
        return BindingBuilder.bind(dispatchAssignQueue()).to(orderExchange()).with(ROUTING_ORDER_CREATED);
    }

    @Bean
    public Binding shopAcceptBinding() {
        return BindingBuilder.bind(shopAcceptQueue()).to(orderExchange()).with(ROUTING_ORDER_PAID);
    }

    /**
     * 阶段 2 就先声明队列与绑定：OutboxService 会立即把 flash.grab 投递到 x.order，
     * 若没有队列绑定消息会静默丢失，违背 Outbox「必达」语义。
     * 阶段 3 只需加 @RabbitListener 消费，不必再动队列声明。
     */
    @Bean
    public Queue flashOrderQueue() {
        return new Queue(QUEUE_FLASH_ORDER);
    }

    @Bean
    public Binding flashOrderBinding() {
        return BindingBuilder.bind(flashOrderQueue()).to(orderExchange()).with(ROUTING_FLASH_GRAB);
    }
}
