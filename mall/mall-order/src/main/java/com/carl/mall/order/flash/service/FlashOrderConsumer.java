package com.carl.mall.order.flash.service;

import com.carl.mall.order.flash.config.FlashRabbitConfig;
import com.carl.mall.order.flash.dto.FlashGrabEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * MQ 消费：抢购成功事件 → 异步落单（real 模式）
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "mall.mock.enabled", havingValue = "false")
public class FlashOrderConsumer {

    private final FlashOrderProcessor processor;

    public FlashOrderConsumer(FlashOrderProcessor processor) {
        this.processor = processor;
    }

    @RabbitListener(queues = FlashRabbitConfig.QUEUE)
    public void onGrabSuccess(FlashGrabEvent event) {
        log.info("[flash-consumer] 收到抢购事件 userId={} item={}", event.getUserId(), event.getItemId());
        processor.process(event);
    }
}
