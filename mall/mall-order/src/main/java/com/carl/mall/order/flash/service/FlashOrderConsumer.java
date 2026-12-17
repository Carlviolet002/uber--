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

    /**
     * 并发消费抢购事件。
     *
     * <p>改前没有 concurrency 参数，Spring AMQP 默认给每个 listener 只开 <b>1 个消费线程</b>。
     * 单笔落单要跑 2 次跨服务 HTTP + 若干次 DB 往返（见 {@link FlashOrderProcessor#process}），
     * 串行下来落单能力只有 20 出头/秒，而抢单侧在秒杀窗口内轻松上百 —— 队列必然积压，
     * 表现就是严格模式压测里 `status=pending` 直到 6s 轮询超时（NOT_SETTLED）。
     *
     * <p>并发数走配置 {@code mall.flash.consumer-concurrency}，默认 `5-10`（下限-上限，
     * SimpleMessageListenerContainer 会按消息堆积情况在 5~10 之间伸缩）。
     * 线程安全前提已确认：{@link FlashOrderProcessor#updateSold} 已改为单条原子 UPDATE，
     * 不再依赖读到的 version，多线程同时扣同一行由 InnoDB 行锁串行化。</p>
     */
    @RabbitListener(queues = FlashRabbitConfig.QUEUE,
            concurrency = "${mall.flash.consumer-concurrency:5-10}")
    public void onGrabSuccess(FlashGrabEvent event) {
        log.info("[flash-consumer] 收到抢购事件 userId={} item={} thread={}",
                event.getUserId(), event.getItemId(), Thread.currentThread().getName());
        String trace = event.getTraceId() == null ? java.util.UUID.randomUUID().toString() : event.getTraceId();
        try (var ignored = org.slf4j.MDC.putCloseable("tradeTrace",trace)) {
            processor.process(event);
        }
    }
}
