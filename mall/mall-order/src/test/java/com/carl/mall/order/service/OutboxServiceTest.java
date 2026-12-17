package com.carl.mall.order.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.carl.mall.common.event.EventPublisher;
import com.carl.mall.order.entity.OutboxEvent;
import com.carl.mall.order.mapper.OutboxMapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

/**
 * OP-3 Outbox 事务消息单元测试（离线、不依赖 Spring 上下文 / H2 / MQ）。
 *
 * <p>桩掉 OutboxMapper 与 EventPublisher，ObjectMapper 用真实实例，覆盖
 * 「登记(enqueue) → 扫描投递(publishPending) → 标记已投递 / 失败重试 / 超限死信」
 * 全链路状态流转，验证事务消息「至少一次」语义的核心保障逻辑。</p>
 *
 * <p>2026-12-11 分片适配：enqueue 增加 userId 分片键（t_outbox 与 t_order 同基因分片，
 * 缺 userId 直接拒绝）；投递成功/失败的落库改为带 user_id 条件的精准路由 UPDATE
 * （{@code update(null, wrapper)}），不再走 {@code updateById} 全路由。</p>
 */
class OutboxServiceTest {

    private OutboxMapper outboxMapper;
    private EventPublisher eventPublisher;
    private OutboxService service;

    static {
        // publishPending 里的 LambdaUpdateWrapper 在解析 OutboxEvent::getXxx 列名时
        // 依赖 MP 的 TableInfo lambda 缓存；纯 Mockito 环境没有 Mapper 注册，手动初始化
        TableInfoHelper.initTableInfo(
                new MapperBuilderAssistant(new MybatisConfiguration(), ""), OutboxEvent.class);
    }

    @BeforeEach
    void setUp() {
        outboxMapper = mock(OutboxMapper.class);
        when(outboxMapper.update(isNull(), any(LambdaUpdateWrapper.class))).thenReturn(1);
        eventPublisher = mock(EventPublisher.class);
        service = new OutboxService(outboxMapper, eventPublisher, new ObjectMapper());
    }

    // ==================== enqueue：事务内登记 ====================

    @Test
    void enqueueShouldInsertPendingEventWithSerializedPayload() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderNo", "NO20261105001");
        payload.put("amount", 8800);

        service.enqueue("order.created", payload, 0L, 2L);

        ArgumentCaptor<OutboxEvent> cap = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxMapper).insert(cap.capture());
        OutboxEvent e = cap.getValue();
        assertEquals(2L, e.getUserId(), "分片键 userId 必须写入");
        assertEquals("order.created", e.getEventType());
        assertEquals(0, e.getStatus());
        assertEquals(0, e.getRetryCount());
        assertEquals(0L, e.getDelayMinutes());
        assertNotNull(e.getCreateTime());
        assertNotNull(e.getPayload());
        assertTrue(e.getPayload().contains("NO20261105001"), "载荷应序列化为 JSON 文本");
        assertTrue(e.getPayload().contains("8800"));
    }

    @Test
    void enqueueShouldCarryDelayMinutesForTimeoutEvent() {
        service.enqueue("order.timeout", Collections.singletonMap("orderNo", "NO-T"), 30L, 3L);

        ArgumentCaptor<OutboxEvent> cap = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxMapper).insert(cap.capture());
        assertEquals(3L, cap.getValue().getUserId());
        assertEquals("order.timeout", cap.getValue().getEventType());
        assertEquals(30L, cap.getValue().getDelayMinutes());
        assertEquals(0, cap.getValue().getStatus());
    }

    @Test
    void enqueueShouldRejectNullUserId() {
        // 无分片键的 outbox 写入会触发全路由 insert，事件无法与订单同片 → 直接拒绝
        assertThrows(IllegalArgumentException.class,
                () -> service.enqueue("order.created", Collections.singletonMap("orderNo", "X"), 0L, null));
        verify(outboxMapper, never()).insert(any(OutboxEvent.class));
    }

    @Test
    void enqueueShouldThrowAndNeverInsertWhenPayloadNotSerializable() throws Exception {
        // 用桩 ObjectMapper 精确模拟序列化失败（checked Exception），验证：
        // enqueue 抛 IllegalStateException 以回滚外层事务，且绝不写入 outbox 表
        ObjectMapper failingMapper = mock(ObjectMapper.class);
        when(failingMapper.writeValueAsString(any()))
                .thenThrow(new JsonProcessingException("serialize failed") {});
        OutboxService failingService = new OutboxService(outboxMapper, eventPublisher, failingMapper);

        assertThrows(IllegalStateException.class,
                () -> failingService.enqueue("order.created", Collections.singletonMap("orderNo", "X"), 0L, 2L));
        verify(outboxMapper, never()).insert(any(OutboxEvent.class));
    }

    // ==================== publishPending：扫描投递 ====================

    @Test
    void publishPendingShouldPublishImmediateEventsAndMarkSent() {
        OutboxEvent a = pending(1L, 2L, "order.created", "{\"orderNo\":\"A\"}", 0L, 0);
        OutboxEvent b = pending(2L, 2L, "order.paid", "{\"orderNo\":\"B\"}", 0L, 0);
        when(outboxMapper.selectList(any())).thenReturn(Arrays.asList(a, b));

        service.publishPending();

        ArgumentCaptor<Object> payloadCap = ArgumentCaptor.forClass(Object.class);
        verify(eventPublisher, times(2)).publish(anyString(), payloadCap.capture());
        Set<String> orderNos = payloadCap.getAllValues().stream()
                .filter(p -> p instanceof Map)
                .map(p -> String.valueOf(((Map<?, ?>) p).get("orderNo")))
                .collect(Collectors.toSet());
        assertEquals(Set.of("A", "B"), orderNos, "JSON 载荷应反序列化为对象后透传");
        verify(eventPublisher, never()).publishDelayed(anyString(), any(), anyLong());

        // 同基因(2%2=0)的两条事件：按基因分组 → 一条精准路由批量 UPDATE 置已投递
        verify(outboxMapper, times(3)).update(isNull(), any(LambdaUpdateWrapper.class));
        verify(outboxMapper, never()).updateById(any(OutboxEvent.class));
    }

    @Test
    void retryReusesTheOriginalEventAfterBrokerRecovery() {
        OutboxEvent event = pending(101L, 2L, "order.created", "{\"orderNo\":\"A\"}", 0L, 0);
        when(outboxMapper.selectList(any())).thenReturn(java.util.List.of(event));
        doThrow(new IllegalStateException("broker offline")).doNothing()
                .when(eventPublisher).publish(eq("order.created"),any());
        service.publishPending();
        assertEquals(1,event.getRetryCount());
        service.publishPending();
        verify(eventPublisher,times(2)).publish(eq("order.created"),any());
        verify(outboxMapper,times(4)).update(isNull(),any(LambdaUpdateWrapper.class));
    }

    @Test
    void publishPendingShouldGroupUpdatesByGene() {
        // 基因 0（userId=2）与基因 1（userId=3）各一条 → 两组 → 两条 UPDATE
        OutboxEvent a = pending(1L, 2L, "order.created", "{\"orderNo\":\"A\"}", 0L, 0);
        OutboxEvent b = pending(2L, 3L, "order.paid", "{\"orderNo\":\"B\"}", 0L, 0);
        when(outboxMapper.selectList(any())).thenReturn(Arrays.asList(a, b));

        service.publishPending();

        verify(eventPublisher, times(2)).publish(anyString(), any());
        verify(outboxMapper, times(4)).update(isNull(), any(LambdaUpdateWrapper.class));
    }

    @Test
    void publishPendingShouldUseDelayedPublishWhenDelayPositive() {
        OutboxEvent e = pending(3L, 2L, "order.timeout", "{\"orderNo\":\"T\"}", 30L, 0);
        when(outboxMapper.selectList(any())).thenReturn(Collections.singletonList(e));

        service.publishPending();

        verify(eventPublisher).publishDelayed(eq("order.timeout"), any(), eq(30L));
        verify(eventPublisher, never()).publish(anyString(), any());
        verify(outboxMapper, times(2)).update(isNull(), any(LambdaUpdateWrapper.class));
    }

    @Test
    void publishPendingShouldIncrementRetryAndKeepPendingOnFailure() {
        OutboxEvent e = pending(4L, 2L, "order.created", "{\"orderNo\":\"F\"}", 0L, 0);
        when(outboxMapper.selectList(any())).thenReturn(Collections.singletonList(e));
        doThrow(new RuntimeException("MQ down")).when(eventPublisher).publish(anyString(), any());

        service.publishPending();

        assertEquals(1, e.getRetryCount());
        assertEquals(0, e.getStatus(), "未达上限前应仍为待投递");
        // 失败路径：一条带 user_id 条件的精准路由 UPDATE（重试计数）
        verify(outboxMapper, times(2)).update(isNull(), any(LambdaUpdateWrapper.class));
    }

    @Test
    void publishPendingShouldMarkDeadLetterAfterMaxRetry() {
        OutboxEvent e = pending(5L, 2L, "order.created", "{\"orderNo\":\"D\"}", 0L, 9);
        when(outboxMapper.selectList(any())).thenReturn(Collections.singletonList(e));
        doThrow(new RuntimeException("MQ down")).when(eventPublisher).publish(anyString(), any());

        service.publishPending();

        assertEquals(10, e.getRetryCount());
        assertEquals(2, e.getStatus(), "重试达上限(10)应置死信");
        verify(outboxMapper, times(2)).update(isNull(), any(LambdaUpdateWrapper.class));
    }

    @Test
    void publishPendingShouldDoNothingWhenQueueEmpty() {
        when(outboxMapper.selectList(any())).thenReturn(Collections.emptyList());

        service.publishPending();

        verify(eventPublisher, never()).publish(anyString(), any());
        verify(eventPublisher, never()).publishDelayed(anyString(), any(), anyLong());
        verify(outboxMapper, never()).update(isNull(), any());
        verify(outboxMapper, never()).updateById(any(OutboxEvent.class));
    }

    @Test
    void publishPendingShouldSwallowScanException() {
        // 表未就绪 / DB 抖动：仅告警，不把异常抛给调度线程
        when(outboxMapper.selectList(any())).thenThrow(new RuntimeException("table not ready"));

        assertDoesNotThrow(() -> service.publishPending());
        verify(eventPublisher, never()).publish(anyString(), any());
    }

    private static OutboxEvent pending(long id, long userId, String type, String jsonPayload,
                                       long delay, int retry) {
        OutboxEvent e = new OutboxEvent();
        e.setId(id);
        e.setUserId(userId);
        e.setRouteSlot(Math.floorMod(userId, 4));
        e.setEventType(type);
        e.setPayload(jsonPayload);
        e.setDelayMinutes(delay);
        e.setStatus(0);
        e.setRetryCount(retry);
        e.setCreateTime(LocalDateTime.now());
        return e;
    }
}
