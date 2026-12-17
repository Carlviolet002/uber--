package com.carl.mall.order.flash.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.carl.mall.common.exception.BizException;
import com.carl.mall.order.flash.config.FlashProperties;
import com.carl.mall.order.flash.config.FlashRabbitConfig;
import com.carl.mall.order.flash.dto.FlashGrabEvent;
import com.carl.mall.order.flash.dto.FlashOrderResult;
import com.carl.mall.order.flash.dto.GrabRequest;
import com.carl.mall.order.flash.dto.GrabResult;
import com.carl.mall.order.flash.entity.FlashActivity;
import com.carl.mall.order.flash.entity.FlashItem;
import com.carl.mall.order.flash.entity.FlashGrabLog;
import com.carl.mall.order.flash.mapper.FlashActivityMapper;
import com.carl.mall.order.flash.mapper.FlashGrabLogMapper;
import com.carl.mall.order.flash.mapper.FlashItemMapper;
import com.carl.mall.order.flash.service.inventory.FlashInventory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 神抢手抢购编排（快路径）：幂等 → Lua 原子扣减 → 发 MQ → 立即返回受理
 */
@Slf4j
@Service
public class FlashGrabService {

    private final FlashInventory inventory;
    private final FlashItemMapper itemMapper;
    private final FlashActivityMapper activityMapper;
    private final FlashGrabLogMapper grabLogMapper;
    private final FlashPushService push;
    private final FlashProperties props;
    private final boolean mockEnabled;
    private final FlashOrderProcessor processor;
    private final FlashRateLimiter rateLimiter;

    @Autowired(required = false)
    private StringRedisTemplate redis;
    @Autowired private org.springframework.transaction.support.TransactionTemplate transactions;
    @Autowired private com.carl.mall.order.service.OutboxService outbox;

    public FlashGrabService(FlashInventory inventory,
                           FlashItemMapper itemMapper,
                           FlashActivityMapper activityMapper,
                           FlashGrabLogMapper grabLogMapper,
                           FlashPushService push,
                           FlashProperties props,
                           FlashOrderProcessor processor,
                           FlashRateLimiter rateLimiter,
                           @Value("${mall.mock.enabled:false}") boolean mockEnabled) {
        this.inventory = inventory;
        this.itemMapper = itemMapper;
        this.activityMapper = activityMapper;
        this.grabLogMapper = grabLogMapper;
        this.push = push;
        this.props = props;
        this.processor = processor;
        this.rateLimiter = rateLimiter;
        this.mockEnabled = mockEnabled;
    }

    public GrabResult grab(Long userId, GrabRequest req) {
        // 令牌桶限流（双层：用户级 + 全局），放在最前面：狂点请求直接 429，不查库不扣库存
        if (!rateLimiter.allow(userId)) {
            throw new BizException(429, "抢购人数过多，请稍后再试");
        }
        Long itemId = req.getActivityItemId();
        FlashItem item = itemMapper.selectById(itemId);
        if (item == null) {
            throw new BizException("活动项不存在");
        }
        if (item.getStatus() != 1) {
            throw new BizException("活动项未上架");
        }
        FlashActivity act = activityMapper.selectById(item.getActivityId());
        if (act == null || act.getStatus() != 2 || act.getDeleted() == 1) {
            throw new BizException("活动未开始或已结束");
        }
        if (req.getIdempotentKey() == null || req.getIdempotentKey().isBlank() || req.getIdempotentKey().length() > 64) {
            throw new BizException("抢购幂等键长度应为 1 到 64 个字符");
        }
        int perLimit = item.getPerLimit() == null ? props.getPerLimitDefault() : item.getPerLimit();
        int num = req.getNum() == null ? 1 : req.getNum();

        // 幂等去重
        boolean first = isFirstGrab(userId, req.getIdempotentKey());
        if (!first) {
            Long remaining = inventory.getAvailable(itemId);
            return new GrabResult(true, "已受理", itemId,
                    remaining == null ? null : remaining.intValue());
        }

        // 落库去重流水
        FlashGrabLog log = new FlashGrabLog();
        log.setUserId(userId);
        log.setIdempotentKey(req.getIdempotentKey());
        log.setItemId(itemId);
        log.setNum(num);
        log.setStatus(0);
        FlashGrabEvent event = new FlashGrabEvent();
        event.setTraceId(org.slf4j.MDC.get("tradeTrace"));
        event.setUserId(userId);
        event.setItemId(itemId);
        event.setActivityId(item.getActivityId());
        event.setShopId(item.getShopId());
        event.setDishId(item.getDishId());
        event.setFlashPrice(item.getFlashPrice());
        event.setNum(num);
        event.setIdempotentKey(req.getIdempotentKey());
        long remaining;
        try {
            if (!mockEnabled) {
                String key = "flash:bought:" + itemId + ":" + userId;
                if (Boolean.FALSE.equals(redis.hasKey(key))) {
                    Long used = grabLogMapper.userQuantity(itemId,userId);
                    redis.opsForValue().setIfAbsent(key, String.valueOf(used == null ? 0L : used));
                }
            }
            remaining = transactions.execute(tx -> {
                // 先锁住用户幂等键，恢复任务可通过同一行的锁定读判定提交结果。
                grabLogMapper.insert(log);
                long left = inventory.reserve(itemId,userId,num,perLimit,log.getId());
                if (left < 0) throw new BizException(left == -3 ? "活动未开启" :
                        left == -2 ? "超过限购数量" : "手慢了，已抢光");
                if (!mockEnabled) {
                    outbox.enqueue(FlashRabbitConfig.ROUTING, event, 0L, userId,
                            com.carl.mall.order.sharding.TradeRoute.slot(userId, true), null);
                }
                return left;
            });
        } catch (DuplicateKeyException duplicate) {
            if (queryResult(userId,req.getIdempotentKey()) == null) throw duplicate;
            return new GrabResult(true, "已受理", itemId, null);
        } catch (RuntimeException failure) {
            releaseDedup(userId,req.getIdempotentKey());
            throw failure;
        }
        try { inventory.confirmed(itemId,userId,num,log.getId()); }
        catch (RuntimeException ignored) { logPending(log.getId()); }
        if (mockEnabled) processor.process(event);
        try { push.pushStock(itemId, remaining); }
        catch (RuntimeException ignored) { /* 结果查询仍可用 */ }
        return new GrabResult(true, "抢购受理中", itemId, (int) remaining);
    }

    /** 抢购结果查询（WS 降级轮询用） */
    public FlashOrderResult queryResult(Long userId, String idempotentKey) {
        FlashGrabLog log = grabLogMapper.selectOne(new LambdaQueryWrapper<FlashGrabLog>()
                .eq(FlashGrabLog::getUserId, userId)
                .eq(FlashGrabLog::getIdempotentKey, idempotentKey));
        if (log == null) {
            return null;
        }
        FlashOrderResult r = new FlashOrderResult();
        r.setUserId(userId);
        r.setItemId(log.getItemId());
        if (log.getStatus() == 1) {
            r.setStatus("success");
            r.setOrderNo(log.getOrderNo());
        } else if (log.getStatus() == 2 || log.getStatus() == 3) {
            r.setStatus("fail");
            r.setMessage(log.getStatus() == 3 ? "订单已撤销" : "抢购失败，请重试");
        } else {
            r.setStatus("pending");
        }
        return r;
    }

    private boolean isFirstGrab(Long userId, String key) {
        if (mockEnabled) {
            FlashGrabLog existing = grabLogMapper.selectOne(new LambdaQueryWrapper<FlashGrabLog>()
                    .eq(FlashGrabLog::getUserId, userId)
                    .eq(FlashGrabLog::getIdempotentKey, key));
            return existing == null;
        }
        String dedupKey = "flash:grab:" + userId + ":" + key;
        Boolean ok = redis.opsForValue().setIfAbsent(dedupKey, "1",
                Duration.ofMinutes(props.getGrabLogTtlMinutes()));
        return Boolean.TRUE.equals(ok);
    }

    private void logPending(Long id) {
        log.warn("预占已提交，等待清理确认标记 id={}",id);
    }

    private void releaseDedup(Long userId, String key) {
        if (!mockEnabled && redis != null) {
            redis.delete("flash:grab:" + userId + ":" + key);
        }
    }
}
