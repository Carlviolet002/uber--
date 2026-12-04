package com.carl.mall.order.flash.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 神抢手 MQ：抢购成功事件异步落单（real 模式）
 */
@Configuration
@ConditionalOnProperty(name = "mall.mock.enabled", havingValue = "false")
public class FlashRabbitConfig {

    public static final String EXCHANGE = "x.flash";
    public static final String QUEUE = "q.flash.grab";
    public static final String ROUTING = "flash.grab.success";

    @Bean
    public TopicExchange flashExchange() {
        return new TopicExchange(EXCHANGE, true, false);
    }

    @Bean
    public Queue flashGrabQueue() {
        return new Queue(QUEUE, true);
    }

    @Bean
    public Binding flashBinding() {
        return new org.springframework.amqp.core.Binding(
                QUEUE, org.springframework.amqp.core.Binding.DestinationType.QUEUE,
                EXCHANGE, ROUTING, null);
    }
}
