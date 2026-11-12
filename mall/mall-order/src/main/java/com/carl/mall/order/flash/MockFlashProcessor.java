package com.carl.mall.order.flash;

import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * mock 模式兜底：MockEventPublisher 只打日志、消息不进队列，
 * 因此由 FlashGrabService 在 enqueue 后同步调一次 Processor，保证双模都能演示完整闭环。
 * 本 Bean 在 real 模式也存在，但内部判断直接跳过，避免可选注入的复杂度。
 */
@Component
@RequiredArgsConstructor
public class MockFlashProcessor {

    private final FlashOrderProcessor processor;

    @Value("${mall.mock.enabled:true}")
    private boolean mock;

    public void processLocal(Map<String, Object> payload) {
        if (mock) {
            processor.process(payload);
        }
    }
}
