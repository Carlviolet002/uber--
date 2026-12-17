package com.carl.mall.order.service;

import com.carl.mall.common.cache.CacheService;
import com.carl.mall.common.constant.OrderStatus;
import com.carl.mall.common.discovery.ServiceEndpointResolver;
import com.carl.mall.common.event.EventPublisher;
import com.carl.mall.common.exception.BizException;
import com.carl.mall.common.resilience.ResilienceTemplate;
import com.carl.mall.order.dto.CreateOrderDTO;
import com.carl.mall.order.entity.Order;
import com.carl.mall.order.entity.OrderDetail;
import com.carl.mall.order.event.OrderCreatedAfterCommitListener;
import com.carl.mall.order.event.OrderCreatedEvent;
import com.carl.mall.order.mapper.OrderDetailMapper;
import com.carl.mall.order.mapper.OrderMapper;
import com.carl.mall.order.mapper.OrderStatusLogMapper;
import com.carl.mall.order.mapper.PaymentMockMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/**
 * OP-8 幂等（uniq_token 唯一约束兜底）+ B5 事务边界（日志/outbox 独立事务）单元测试。
 *
 * <p>纯 Mockito，不起 Spring 上下文 / H2 / MQ：直接 new OrderService 并桩掉全部依赖，
 * 用 ReflectionTestUtils 注入 @Value 私有字段，聚焦 persistOrder 的
 * 「首次落库 / 重复 token 命中 / 订单号冲突重试耗尽」三条路径。</p>
 *
 * <p>注意：self 必须指回 service 本身（正常运行时是 Spring 自注入代理）。
 * writeStatusLogNewTx 通过 self 调用（AFTER_COMMIT 模拟），self 为 null 时会被
 * catch 掉只打 warn 日志，导致状态日志断言全部失效。outbox 登记已在 persistOrder
 * 主事务内直接调用（t_outbox 与 t_order 同片后不再需要独立事务）。</p>
 */
class OrderServiceIdempotencyTest {

    private OrderMapper orderMapper;
    private OrderDetailMapper orderDetailMapper;
    private OrderStatusLogMapper orderStatusLogMapper;
    private CacheService cacheService;
    private OutboxService outboxService;
    private OrderService service;
    private OrderCreatedAfterCommitListener afterCommitListener;

    @BeforeEach
    void setUp() {
        orderMapper = mock(OrderMapper.class);
        orderDetailMapper = mock(OrderDetailMapper.class);
        orderStatusLogMapper = mock(OrderStatusLogMapper.class);
        cacheService = mock(CacheService.class);
        outboxService = mock(OutboxService.class);

        // 事务事件发布器：单测无 Spring 上下文，用 doAnswer 在 publishEvent 时同步调用监听器，
        // 模拟 AFTER_COMMIT 行为，使「状态日志/outbox 登记」断言保持有效。
        ApplicationEventPublisher eventPublisher = mock(ApplicationEventPublisher.class);
        doAnswer(inv -> {
            Object evt = inv.getArgument(0);
            if (evt instanceof OrderCreatedEvent) {
                afterCommitListener.onOrderCreated((OrderCreatedEvent) evt);
            }
            return null;
        }).when(eventPublisher).publishEvent(any(Object.class));

        service = new OrderService(
                orderMapper,
                orderDetailMapper,
                orderStatusLogMapper,
                mock(PaymentMockMapper.class),
                mock(OrderStateMachine.class),
                cacheService,
                mock(EventPublisher.class),
                new ObjectMapper(),
                mock(ResilienceTemplate.class),
                mock(ServiceEndpointResolver.class),
                outboxService,
                eventPublisher);
        ReflectionTestUtils.setField(service, "deliveryFee", new BigDecimal("5.00"));
        ReflectionTestUtils.setField(service, "payTimeoutMinutes", 15);
        ReflectionTestUtils.setField(service, "mqTimeoutEnabled", false);
        // 自注入代理：单测中直接指回自身，让 REQUIRES_NEW 方法的真实方法体被执行
        ReflectionTestUtils.setField(service, "self", service);
        // 监听器依赖的 service 要在 service 构造后注入（上面先 new 监听器时 service 尚未赋值）
        afterCommitListener = new OrderCreatedAfterCommitListener(service);
    }

    @Test
    void persistOrderShouldWriteUniqTokenAndEnqueueOutboxOnFirstInsert() {
        String key = "idempotent:KEY-3";
        // 模拟 MyBatis-Plus 自增主键回填，否则 order.getId() 拆箱会 NPE
        doAnswer(inv -> {
            ((Order) inv.getArgument(0)).setId(1001L);
            return 1;
        }).when(orderMapper).insert(any(Order.class));
        OrderDetail detail = new OrderDetail();
        detail.setDishId(7L);
        List<OrderDetail> details = List.of(detail);

        Order result = service.persistOrder(1L, dto(), 120.0, 30.0, 121.0, 31.0,
                new BigDecimal("50.00"), new BigDecimal("50.00"), details, LocalDateTime.now(), key);

        ArgumentCaptor<Order> cap = ArgumentCaptor.forClass(Order.class);
        verify(orderMapper).insert(cap.capture());
        assertEquals(key, cap.getValue().getUniqToken(), "幂等令牌应随订单落库（唯一约束的键）");
        assertEquals(OrderStatus.PENDING_PAY, cap.getValue().getStatus());
        assertNotNull(result.getOrderNo());
        assertEquals(21, result.getOrderNo().length(), "订单号=14位时间戳+0+5位随机+1位路由");
        assertEquals(1001L, result.getId());
        verify(orderDetailMapper).insertBatch(details);
        verify(orderStatusLogMapper).insert(any());
        verify(cacheService).set(eq(key), eq(result.getOrderNo()), eq(3600L));
        verify(outboxService).enqueue(eq("order.created"), any(), eq(0L), eq(1L), eq(4), anyString());
        verify(outboxService, never()).enqueue(eq("order.timeout"), any(), anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    void persistOrderShouldReturnExistingOrderOnDuplicateTokenAndSkipAllWrites() {
        String key = "idempotent:KEY-1";
        Order existing = new Order();
        existing.setId(9001L);
        existing.setOrderNo("NO-EXISTING");
        existing.setUniqToken(key);
        when(orderMapper.insert(any(Order.class)))
                .thenThrow(new DuplicateKeyException("Duplicate entry for key 'uk_uniq_token'"));
        when(orderMapper.selectOne(any())).thenReturn(existing);

        Order result = service.persistOrder(1L, dto(), 120.0, 30.0, 121.0, 31.0,
                new BigDecimal("50.00"), new BigDecimal("50.00"), List.of(), LocalDateTime.now(), key);

        assertSame(existing, result, "重复提交应返回首单，而非新建订单");
        assertEquals("NO-EXISTING", result.getOrderNo());
        verify(orderDetailMapper, never()).insertBatch(any());
        verify(orderStatusLogMapper, never()).insert(any());
        verify(cacheService, never()).set(anyString(), anyString(), anyLong());
        verify(outboxService, never()).enqueue(anyString(), any(), anyLong(), anyLong(), anyInt(), anyString());
    }

    @Test
    void persistOrderShouldThrowBizExceptionWhenOrderNoCollidesThreeTimes() {
        // 唯一键冲突但查不到同 token 订单 → 判定为「订单号撞车」，重试 3 次后抛 BizException。
        // 不能透传 DuplicateKeyException：那是「幂等命中」的语义，会把撞号误报成重复下单。
        String key = "idempotent:KEY-2";
        // ⚠️ 不能用 ArgumentCaptor 比较：3 次 insert 传的是同一个 Order 实例，
        // captor 只保存引用，重试时 setOrderNo 会把前两次的快照一起覆盖。
        List<String> generatedNos = new ArrayList<>();
        doAnswer(inv -> {
            generatedNos.add(((Order) inv.getArgument(0)).getOrderNo());
            throw new DuplicateKeyException("Duplicate entry for key 'uk_order_no'");
        }).when(orderMapper).insert(any(Order.class));
        when(orderMapper.selectOne(any())).thenReturn(null);

        assertThrows(BizException.class, () ->
                service.persistOrder(1L, dto(), 120.0, 30.0, 121.0, 31.0,
                        new BigDecimal("50.00"), new BigDecimal("50.00"), List.of(), LocalDateTime.now(), key));

        // 首次 + 2 次重试 = 3 次插入尝试，且每次订单号都必须重新生成（互不相同）
        assertEquals(3, generatedNos.size());
        assertEquals(3, new HashSet<>(generatedNos).size(), "撞号后必须重新生成订单号，不能复用同一个");
    }

    @Test
    void persistOrderShouldNotEnqueueOrderCreatedForPickup() {
        doAnswer(inv -> {
            ((Order) inv.getArgument(0)).setId(1002L);
            return 1;
        }).when(orderMapper).insert(any(Order.class));
        CreateOrderDTO pickup = dto();
        pickup.setDeliveryType("PICKUP");

        Order result = service.persistOrder(1L, pickup, 113.66, 34.76, 113.66, 34.76,
                new BigDecimal("45.00"), new BigDecimal("45.00"), List.of(), LocalDateTime.now(),
                "idempotent:KEY-PICKUP");

        ArgumentCaptor<Order> cap = ArgumentCaptor.forClass(Order.class);
        verify(orderMapper).insert(cap.capture());
        assertEquals("PICKUP", cap.getValue().getDeliveryType());
        assertEquals(0, BigDecimal.ZERO.compareTo(cap.getValue().getDeliveryFee()), "自提应免配送费");
        // 源头隔离：自提单不登记 order.created，派单池永远看不到它
        verify(outboxService, never()).enqueue(eq("order.created"), any(), anyLong(), anyLong(), anyInt(), anyString());
        assertNotNull(result.getOrderNo());
    }

    private static CreateOrderDTO dto() {
        CreateOrderDTO dto = new CreateOrderDTO();
        dto.setShopId(10L);
        dto.setAddressId(20L);
        dto.setIdempotentKey("KEY");
        dto.setRemark("不要辣");
        dto.setTableware(1);
        dto.setExpectTime("12:30");
        return dto;
    }
}
