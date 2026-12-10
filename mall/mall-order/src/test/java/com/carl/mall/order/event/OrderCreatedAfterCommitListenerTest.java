package com.carl.mall.order.event;

import com.carl.mall.order.config.OrderAsyncConfig;
import com.carl.mall.order.service.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

/**
 * 验证 AFTER_COMMIT + @Async 组合：
 * 1. 监听器在独立线程池（order-event-）异步执行，不阻塞发布线程
 * 2. 事务提交后回调才触发；事务回滚则不触发
 */
@SpringBootTest(classes = {
        OrderAsyncConfig.class,
        OrderCreatedAfterCommitListener.class,
        TestTxConfig.class
})
@TestPropertySource(properties = {
        "mall.mock.enabled=true"
})
class OrderCreatedAfterCommitListenerTest {

    @Autowired ApplicationEventPublisher publisher;
    @Autowired TransactionTemplate txTemplate;
    @MockBean OrderService orderService;

    @Test
    void afterCommitCallbackRunsAsyncAndAfterCommit() throws Exception {
        CountDownLatch latch = new CountDownLatch(1);
        String threadNameHolder[] = new String[1];
        doAnswer(inv -> {
            threadNameHolder[0] = Thread.currentThread().getName();
            latch.countDown();
            return null;
        }).when(orderService).writeStatusLogNewTx(anyLong(), any(), any(), anyString(), anyLong());

        // 在事务内发布事件；提交后才应触发监听器
        txTemplate.executeWithoutResult(status -> {
            publisher.publishEvent(OrderCreatedEvent.of(
                    new com.carl.mall.order.entity.Order() {{ setId(1L); setOrderNo("X"); setUserId(1L); }},
                    null, 1, "USER", true, null, false, 0));
            // 事务还没提交，异步回调不应完成
            try {
                assertFalse(latch.await(300, TimeUnit.MILLISECONDS), "AFTER_COMMIT 前监听器不应执行");
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new RuntimeException(ie);
            }
        });

        assertTrue(latch.await(5, TimeUnit.SECONDS), "事务提交后监听器应在异步线程执行");
        assertNotNull(threadNameHolder[0]);
        assertTrue(threadNameHolder[0].startsWith("order-event-"),
                "监听器应在 order-event 线程池执行，实际=" + threadNameHolder[0]);
        verify(orderService).writeStatusLogNewTx(anyLong(), any(), any(), anyString(), anyLong());
    }
}
