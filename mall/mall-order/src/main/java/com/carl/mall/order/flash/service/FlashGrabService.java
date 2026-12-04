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
import org.springframework.amqp.rabbit.core.RabbitTemplate;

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
    @Autowired(required = false)
    private RabbitTemplate rabbit;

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
        int perLimit = item.getPerLimit() == null ? props.getPerLimitDefault() : item.getPerLimit();
        int num = req.getNum() == null ? 1 : req.getNum();

        // 幂等去重
        boolean first = isFirstGrab(userId, req.getIdempotentKey());
        if (!first) {
            Long remaining = inventory.getAvailable(itemId);
            return new GrabResult(true, "已受理", itemId,
                    remaining == null ? null : remaining.intValue());
        }

        // Lua 原子扣减
        long remaining = inventory.grab(itemId, userId, num, perLimit, true);
        if (remaining < 0) {
            releaseDedup(userId, req.getIdempotentKey());
            if (remaining == -3) {
                throw new BizException("活动未开启");
            } else if (remaining == -2) {
                throw new BizException("超过限购数量");
            } else {
                throw new BizException("手慢了，已抢光");
            }
        }

        // 落库去重流水
        FlashGrabLog log = new FlashGrabLog();
        log.setUserId(userId);
        log.setIdempotentKey(req.getIdempotentKey());
        log.setItemId(itemId);
        log.setNum(num);
        log.setStatus(0);
        try {
            grabLogMapper.insert(log);
        } catch (DuplicateKeyException e) {
            // 并发同键，已受理
        }

        // 推送库存变化（实时）
        push.pushStock(itemId, remaining);

        // 异步落单（MQ or 同步）
        FlashGrabEvent event = new FlashGrabEvent();
        event.setUserId(userId);
        event.setItemId(itemId);
        event.setActivityId(item.getActivityId());
        event.setShopId(item.getShopId());
        event.setDishId(item.getDishId());
        event.setFlashPrice(item.getFlashPrice());
        event.setNum(num);
        event.setIdempotentKey(req.getIdempotentKey());
        if (mockEnabled) {
            processor.process(event);
        } else if (rabbit != null) {
            rabbit.convertAndSend(FlashRabbitConfig.EXCHANGE, FlashRabbitConfig.ROUTING, event);
        } else {
            processor.process(event);
        }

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
        } else if (log.getStatus() == 2) {
            r.setStatus("fail");
            r.setMessage("抢购失败，请重试");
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

    private void releaseDedup(Long userId, String key) {
        if (!mockEnabled && redis != null) {
            redis.delete("flash:grab:" + userId + ":" + key);
        }
    }
}
