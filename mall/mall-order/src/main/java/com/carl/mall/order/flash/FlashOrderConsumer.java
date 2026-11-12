package com.carl.mall.order.flash;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Map;

/** real 模式：消费 q.flash.order（Outbox eventType=flash.grab 的 routingKey 绑定） */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(name = "mall.mock.enabled", havingValue = "false")
public class FlashOrderConsumer {

    private final FlashOrderProcessor processor;

    @RabbitListener(queues = "q.flash.order")
    public void onMessage(Map<String, Object> payload) {
        processor.process(payload);
    }
}
