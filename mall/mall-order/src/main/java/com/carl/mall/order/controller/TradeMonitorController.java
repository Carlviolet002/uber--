package com.carl.mall.order.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.carl.mall.common.constant.CommonConstant;
import com.carl.mall.common.constant.RoleBitmask;
import com.carl.mall.common.exception.BizException;
import com.carl.mall.common.result.Result;
import com.carl.mall.order.entity.*;
import com.carl.mall.order.mapper.*;
import com.carl.mall.order.sharding.TradeRoute;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import java.util.*;

@RestController
@RequestMapping("/order/ops")
@RequiredArgsConstructor
public class TradeMonitorController {
    private final ObjectProvider<com.carl.mall.order.config.ShardingDataSourceConfig> config;
    private final com.carl.mall.order.service.ServiceHealthSnapshot health;
    private final org.springframework.core.env.Environment env;
    private final OrderMapper orders;
    private final OrderStatusLogMapper logs;
    private final OutboxMapper events;
    private final ObjectProvider<StringRedisTemplate> redis;
    private final ObjectProvider<RabbitTemplate> rabbit;
    @Value("${mall.sharding.enabled:false}") private boolean sharded;
    @Value("${mall.mock.enabled:true}") private boolean mock;
    private volatile Map<String,Object> snapshot;
    private volatile long expires;

    private void admin(long roles) {
        if (!RoleBitmask.has(roles, RoleBitmask.ADMIN)) throw new BizException("仅管理员可查看");
    }

    @GetMapping("/summary")
    public synchronized Result<Map<String,Object>> summary(@RequestHeader(CommonConstant.HEADER_USER_ROLES) long roles) {
        admin(roles);
        if (snapshot != null && System.currentTimeMillis() < expires) return Result.ok(snapshot);
        List<Map<String,Object>> rows = new ArrayList<>();
        for (int slot : new int[]{4,0,1,2,3}) {
            Map<String,Object> row = new LinkedHashMap<>();
            row.put("slot", slot);
            String source = mock ? "H2" : env.matchesProfiles("single") ? "single (3309)" : "real";
            if (sharded) {
                source = env.matchesProfiles("trade-lab") ? "lab" : TradeRoute.database(slot);
            }
            row.put("source", source);
            long start = System.nanoTime();
            try {
                row.put("orders", orders.selectCount(new LambdaQueryWrapper<Order>().eq(Order::getRouteSlot, slot)));
                row.put("pending", events.selectCount(new LambdaQueryWrapper<OutboxEvent>()
                        .eq(OutboxEvent::getRouteSlot, slot).in(OutboxEvent::getStatus, 0,3,4)));
                row.put("dead", events.selectCount(new LambdaQueryWrapper<OutboxEvent>()
                        .eq(OutboxEvent::getRouteSlot, slot).eq(OutboxEvent::getStatus, 2)));
                row.put("state","正常");
            } catch (RuntimeException ex) { row.put("state","查询失败"); }
            row.put("elapsed", (System.nanoTime()-start)/1_000_000);
            rows.add(row);
        }
        Map<String,Object> data = new LinkedHashMap<>();
        data.put("rows",rows);
        var shard = config.getIfAvailable();
        data.put("pools", shard == null ? Map.of() : shard.poolSnapshot());
        var runtime = Runtime.getRuntime();
        data.put("heapMiB", (runtime.totalMemory()-runtime.freeMemory())/1048576);
        data.put("threads", java.lang.management.ManagementFactory.getThreadMXBean().getThreadCount());
        var samples = new java.util.concurrent.ConcurrentHashMap<String,Map<String,Long>>();
        data.put("services", mock ? Map.of("order","MOCK") : health.read(samples));
        data.put("runtime",samples);
        data.put("time", java.time.LocalDateTime.now());
        data.put("redis", mock ? "模拟" : "不可用");
        data.put("queue", mock ? "模拟" : "不可用");
        if (!mock) {
            try (var conn = Objects.requireNonNull(redis.getObject().getConnectionFactory()).getConnection()) {
                data.put("redis", conn.ping());
            } catch (RuntimeException ignored) { /* 保留不可用 */ }
            try {
                Long count = rabbit.getObject().execute(ch -> ch.messageCount("q.flash.grab"));
                if (count != null) data.put("queue",count);
            } catch (RuntimeException ignored) { /* 保留不可用 */ }
        }
        snapshot = data;
        expires = System.currentTimeMillis()+15000;
        return Result.ok(data);
    }

    @GetMapping("/dead")
    public Result<List<OutboxEvent>> dead(@RequestHeader(CommonConstant.HEADER_USER_ROLES) long roles,
                                          @RequestParam("slot") int slot) {
        admin(roles);
        TradeRoute.database(slot);
        return Result.ok(events.selectList(new LambdaQueryWrapper<OutboxEvent>()
                .select(OutboxEvent::getId,OutboxEvent::getEventType,OutboxEvent::getRetryCount,
                        OutboxEvent::getCreateTime,OutboxEvent::getTraceId)
                .eq(OutboxEvent::getRouteSlot,slot).eq(OutboxEvent::getStatus,2)
                .orderByDesc(OutboxEvent::getId).last("limit 100")));
    }

    @PostMapping("/dead/{slot}/{id}/retry")
    public Result<Void> retry(@RequestHeader(CommonConstant.HEADER_USER_ROLES) long roles,
            @RequestHeader(CommonConstant.HEADER_USER_ID) long actor,
            @PathVariable("slot") int slot, @PathVariable("id") long id) {
        admin(roles);
        TradeRoute.database(slot);
        // 仅放行有流水状态保护或原子去重的事件。保留原事件 ID，重复提交不再匹配。
        int changed = events.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<OutboxEvent>()
                .eq(OutboxEvent::getRouteSlot,slot).eq(OutboxEvent::getId,id)
                .eq(OutboxEvent::getStatus,2).in(OutboxEvent::getEventType,"stock.refund","flash.grab.success")
                .set(OutboxEvent::getStatus,0).set(OutboxEvent::getRetryCount,0)
                .set(OutboxEvent::getClaimId,null).set(OutboxEvent::getAvailableAt,null));
        org.slf4j.LoggerFactory.getLogger(getClass()).info("outbox.retry actor={} slot={} event={} changed={}",actor,slot,id,changed);
        if(changed!=1) throw new BizException("事件已处理或该类型不允许自动重投");
        expires=0;
        return Result.ok();
    }

    @GetMapping("/trace")
    public Result<Map<String,Object>> trace(@RequestHeader(CommonConstant.HEADER_USER_ROLES) long roles,
                                            @RequestParam("orderNo") String no) {
        admin(roles);
        Order order = orders.selectOne(new LambdaQueryWrapper<Order>().eq(Order::getOrderNo,no));
        if (order == null) throw new BizException("未找到订单");
        var history = logs.selectList(new LambdaQueryWrapper<OrderStatusLog>()
                .eq(OrderStatusLog::getRouteSlot,order.getRouteSlot()).eq(OrderStatusLog::getOrderId,order.getId())
                .orderByAsc(OrderStatusLog::getTime,OrderStatusLog::getId));
        var messages = events.selectList(new LambdaQueryWrapper<OutboxEvent>()
                .select(OutboxEvent::getTraceId,OutboxEvent::getEventType,OutboxEvent::getStatus,OutboxEvent::getCreateTime,
                        OutboxEvent::getSentTime,OutboxEvent::getRetryCount)
                .eq(OutboxEvent::getRouteSlot,order.getRouteSlot()).eq(OutboxEvent::getOrderNo,no)
                .orderByDesc(OutboxEvent::getId).last("limit 100"));
        Map<String,Object> data = new LinkedHashMap<>();
        data.put("slot",order.getRouteSlot());
        data.put("history", history.stream().map(l -> Map.of("time",String.valueOf(l.getTime()),
                "from",String.valueOf(l.getFromStatus()),"to",String.valueOf(l.getToStatus()),
                "operator",String.valueOf(l.getOperatorType()))).toList());
        data.put("events",messages);
        return Result.ok(data);
    }
}
