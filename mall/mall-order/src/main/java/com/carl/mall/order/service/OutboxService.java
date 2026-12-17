package com.carl.mall.order.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.carl.mall.common.event.EventPublisher;
import com.carl.mall.order.entity.OutboxEvent;
import com.carl.mall.order.mapper.OutboxMapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * OP-3 Outbox 事务消息投递器。
 *
 * <p>写入：{@link #enqueue} 由业务方在【同一事务】内调用（如 OrderService.persistOrder），
 * 与订单写入原子提交——业务成功则事件必在 outbox，业务回滚则事件一并回滚，
 * 彻底消除"事务提交后发 MQ 但进程崩溃导致事件丢失"的窗口。</p>
 *
 * <p>投递：{@link #publishPending} 由调度线程周期扫描 status=0 的事件并发送到 MQ，
 * 成功后置已投递（status=1）；失败重试，超过 {@link #MAX_RETRY} 置死信（status=2）。
 * 语义为"至少一次"，消费端需幂等（订单服务各消费方按 orderNo/状态机天然幂等）。</p>
 */
@Slf4j
@Service
public class OutboxService {
    @org.springframework.beans.factory.annotation.Autowired
    private com.carl.mall.order.flash.service.inventory.FlashInventory inventory;

    private static final int MAX_RETRY = 10;

    /**
     * 单批扫描条数。
     *
     * <p>改前写死 50，配合 1s 间隔，理论投递能力约 45 条/s；而下单 1260/s 时每单产生 1 条事件，
     * 产出速度是投递速度的 28 倍 —— 压测 60s 能堆出 7 万条待投递记录，压测结束后还要靠后台
     * 慢慢消化。提到 200/批 + 200ms 间隔后，理论投递能力到 800~1000 条/s 量级。</p>
     */
    @Value("${mall.order.outbox.batch-size:200}")
    private int batchSize;

    private final OutboxMapper outboxMapper;
    private final EventPublisher eventPublisher;
    private final ObjectMapper objectMapper;

    public OutboxService(OutboxMapper outboxMapper, EventPublisher eventPublisher, ObjectMapper objectMapper) {
        this.outboxMapper = outboxMapper;
        this.eventPublisher = eventPublisher;
        this.objectMapper = objectMapper;
    }

    /**
     * 在同一事务内登记一条待投递事件（调用方需处于 @Transactional 中）。
     *
     * <p>{@code userId} 是分片键：t_outbox 与 t_order 同基因分片，调用方（persistOrder）
     * 必须传订单归属用户的 userId，保证事件与订单落同一物理分片 → 本地事务原子。</p>
     */
    public void enqueue(String eventType, Object payload, long delayMinutes, Long userId) {
        enqueue(eventType, payload, delayMinutes, userId, 4, null);
    }

    public void enqueue(String eventType, Object payload, long delayMinutes, Long userId, int slot, String orderNo) {
        if (userId == null) {
            // 无分片键的 outbox 写入会触发全路由 insert，事件无法与订单同片，直接拒绝
            throw new IllegalArgumentException("Outbox 事件缺少 userId 分片键：" + eventType);
        }
        OutboxEvent event = new OutboxEvent();
        String trace = org.slf4j.MDC.get("tradeTrace");
        event.setTraceId(trace == null ? java.util.UUID.randomUUID().toString() : trace);
        event.setOrderNo(orderNo);
        event.setRouteSlot(slot);
        event.setUserId(userId);
        event.setEventType(eventType);
        try {
            event.setPayload(objectMapper.writeValueAsString(payload));
        } catch (Exception e) {
            // 序列化失败属编码问题，抛出以回滚外层事务，避免订单落库却无对应事件
            throw new IllegalStateException("Outbox 事件序列化失败：" + eventType, e);
        }
        event.setDelayMinutes(delayMinutes);
        event.setStatus(0);
        event.setRetryCount(0);
        event.setCreateTime(LocalDateTime.now());
        outboxMapper.insert(event);
    }

    // 以 claimId 隔离并发投递器，租约超时后允许重新认领。
    @Scheduled(fixedDelayString = "${mall.order.outbox.interval-ms:200}",
            initialDelayString = "${mall.order.outbox.initial-delay-ms:3000}")
    public void publishPending() {
        if (!sharded) {
            publishSlot(null);
            return;
        }
        for (int slot : new int[]{4,0,1,2,3}) {
            try { publishSlot(slot); }
            catch (RuntimeException ex) { log.warn("Outbox 槽 {} 投递中断", slot, ex); }
        }
    }

    @Value("${mall.sharding.enabled:false}")
    private boolean sharded;

    private void publishSlot(Integer slot) {
        List<OutboxEvent> list;
        try {
            list = outboxMapper.selectList(new LambdaQueryWrapper<OutboxEvent>()
                    .eq(slot != null, OutboxEvent::getRouteSlot, slot)
                    .in(OutboxEvent::getStatus, 0, 3, 4)
                    .and(w -> w.isNull(OutboxEvent::getAvailableAt).or().le(OutboxEvent::getAvailableAt, LocalDateTime.now()))
                    .orderByAsc(OutboxEvent::getId)
                    .last("limit " + batchSize));
        } catch (Exception e) {
            // 表未就绪 / DB 抖动时仅告警，不中断调度
            log.warn("[outbox] 扫描待发事件失败：{}", e.getMessage());
            return;
        }
        if (list == null || list.isEmpty()) {
            return;
        }

        String claim = java.util.UUID.randomUUID().toString();
        List<OutboxEvent> sentEvents = new ArrayList<>(list.size());
        for (OutboxEvent event : list) {
            var now = LocalDateTime.now();
            if (outboxMapper.update(null, new LambdaUpdateWrapper<OutboxEvent>()
                    .eq(OutboxEvent::getRouteSlot, event.getRouteSlot())
                    .eq(OutboxEvent::getId, event.getId())
                    .in(OutboxEvent::getStatus, 0, 3, 4)
                    .and(w -> w.isNull(OutboxEvent::getAvailableAt).or().le(OutboxEvent::getAvailableAt, now))
                    .set(OutboxEvent::getStatus, 3).set(OutboxEvent::getClaimId, claim)
                    .set(OutboxEvent::getAvailableAt, now.plusSeconds(Math.max(60L, 6L * list.size())))) != 1) continue;
            String trace = event.getTraceId() == null ? event.getId().toString() : event.getTraceId();
            try (var ignored = org.slf4j.MDC.putCloseable("tradeTrace",trace);
                 var marker = org.slf4j.MDC.putCloseable("eventId",event.getId().toString())) {
                Object payload = com.carl.mall.order.flash.config.FlashRabbitConfig.ROUTING.equals(event.getEventType())
                        ? objectMapper.readValue(event.getPayload(), com.carl.mall.order.flash.dto.FlashGrabEvent.class)
                        : objectMapper.readValue(event.getPayload(), Object.class);
                long delay = event.getDelayMinutes() == null ? 0L : event.getDelayMinutes();
                if ("stock.refund".equals(event.getEventType())) {
                    Map<?,?> m = (Map<?,?>) payload;
                    inventory.refundOnce(Long.parseLong(m.get("item").toString()),
                            Long.parseLong(m.get("user").toString()), Integer.parseInt(m.get("qty").toString()),
                            m.get("ref").toString());
                } else if (delay > 0) {
                    eventPublisher.publishDelayed(event.getEventType(), payload, delay);
                } else {
                    eventPublisher.publish(event.getEventType(), payload);
                }
                sentEvents.add(event);
            } catch (Exception e) {
                int retry = (event.getRetryCount() == null ? 0 : event.getRetryCount()) + 1;
                event.setRetryCount(retry);
                if (retry >= MAX_RETRY) {
                    event.setStatus(2);
                    log.error("[outbox] 投递失败超限置死信 id={} type={} retry={}", event.getId(), event.getEventType(), retry);
                } else {
                    log.warn("[outbox] 投递失败(第{}次) id={} type={}：{}", retry, event.getId(), event.getEventType(), e.getMessage());
                }
                outboxMapper.update(null, new LambdaUpdateWrapper<OutboxEvent>()
                        // 带 user_id 条件精准路由到单片，避免无分片键的全路由 UPDATE
                        .eq(OutboxEvent::getRouteSlot, event.getRouteSlot())
                        .eq(OutboxEvent::getId, event.getId())
                        .eq(OutboxEvent::getUserId, event.getUserId())
                        .set(OutboxEvent::getRetryCount, retry)
                        .eq(OutboxEvent::getClaimId, claim)
                        .set(OutboxEvent::getStatus, retry >= MAX_RETRY ? 2 : 4)
                        .set(OutboxEvent::getAvailableAt, now.plusSeconds(1L << Math.min(8, retry))));
            }
        }
        if (!sentEvents.isEmpty()) {
            // 按基因分组批量置"已投递"：每组一条 UPDATE，均带 user_id 条件精准路由到单片，
            // 避免 WHERE id IN(...) 无分片键导致 4 张实际表全路由。
            Map<Long, List<Long>> byGene = new HashMap<>();
            Map<Long, List<Long>> geneUsers = new HashMap<>();
            for (OutboxEvent event : sentEvents) {
                long gene = event.getRouteSlot() == null ? 4L : event.getRouteSlot();
                byGene.computeIfAbsent(gene, k -> new ArrayList<>()).add(event.getId());
                geneUsers.computeIfAbsent(gene, k -> new ArrayList<>()).add(event.getUserId());
            }
            for (Map.Entry<Long, List<Long>> entry : byGene.entrySet()) {
                outboxMapper.update(null, new LambdaUpdateWrapper<OutboxEvent>()
                        .eq(OutboxEvent::getRouteSlot, entry.getKey().intValue())
                        .in(OutboxEvent::getId, entry.getValue())
                        .in(OutboxEvent::getUserId, geneUsers.get(entry.getKey()))
                        .eq(OutboxEvent::getClaimId, claim)
                        .set(OutboxEvent::getStatus, 1)
                        .set(OutboxEvent::getSentTime, LocalDateTime.now()));
            }
        }
    }
}
