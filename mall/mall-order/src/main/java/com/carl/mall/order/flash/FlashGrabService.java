package com.carl.mall.order.flash;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.carl.mall.common.cache.CacheService;
import com.carl.mall.order.flash.config.FlashProperties;
import com.carl.mall.order.flash.entity.FlashActivity;
import com.carl.mall.order.flash.entity.FlashItem;
import com.carl.mall.order.flash.mapper.FlashActivityMapper;
import com.carl.mall.order.flash.mapper.FlashItemMapper;
import com.carl.mall.order.service.OutboxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 同步判定链路：按 itemId 抢购 → 结果 QUEUEING → Outbox 登记。
 * 可见性硬门槛：活动未开启(status!=1) 时查询与抢购一律拒绝，接口层强制。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FlashGrabService {

    private static final Map<Long, String> CODE_MSG = Map.of(
            -1L, "活动未开始",
            -2L, "活动已结束",
            -3L, "您已抢过该商品",
            -4L, "已抢光");

    private final FlashActivityMapper activityMapper;
    private final FlashItemMapper itemMapper;
    private final FlashInventory inventory;
    private final CacheService cacheService;
    private final OutboxService outboxService;
    private final FlashProperties props;
    private final MockFlashProcessor mockProcessor;

    public Map<String, Object> grab(Long userId, Long itemId, Long addressId) {
        if (!props.isEnabled()) return fail(-1L, "活动未开始");
        FlashItem item;
        FlashActivity act;
        try {
            item = itemMapper.selectById(itemId);
            if (item == null || item.getStatus() == null || item.getStatus() != 1) {
                return fail(-1L, "活动未开始");
            }
            act = activityMapper.selectById(item.getActivityId());
        } catch (Exception e) {
            log.debug("[flash] 查询商品失败：{}", e.getMessage());
            return fail(-1L, "活动未开始");
        }
        // 硬门槛：活动必须已开启且未被关闭
        if (act == null || act.getStatus() == null || act.getStatus() != 1
                || act.getEnabled() == null || act.getEnabled() != 1) {
            return fail(-1L, "活动未开始");
        }

        int round = act.getRound() == null ? 1 : act.getRound();
        String txId = UUID.randomUUID().toString().replace("-", "");
        long code = inventory.grab(act.getId(), itemId, round, userId, txId);
        if (code != 1L) return fail(code, CODE_MSG.getOrDefault(code, "抢购失败"));

        cacheService.set(resultKey(txId), "QUEUEING", props.getResultTtlSeconds());

        // payload 不带价格：落单价格只从 t_flash_item 读，杜绝伪造
        Map<String, Object> payload = new HashMap<>();
        payload.put("txId", txId);
        payload.put("itemId", itemId);
        payload.put("activityId", act.getId());
        payload.put("userId", userId);
        payload.put("addressId", addressId);
        payload.put("round", round);
        outboxService.enqueue(props.getEventType(), payload, 0);
        // mock 模式无 MQ，本地同步处理；real 模式内部判断跳过，由 q.flash.order 异步消费
        mockProcessor.processLocal(payload);
        log.info("[flash] 获得资格 itemId={} userId={} txId={}", itemId, userId, txId);

        Map<String, Object> data = new HashMap<>();
        data.put("status", "QUEUEING");
        data.put("token", txId);
        data.put("itemId", itemId);
        data.put("activityId", act.getId());
        data.put("msg", "已获得资格，正在排队下单");
        return data;
    }

    /** 用户端：只返回已开启活动下已生效的报名项（扁平列表，前端零结构改动） */
    public List<Map<String, Object>> activities() {
        List<Map<String, Object>> out = new ArrayList<>();
        List<FlashActivity> acts;
        try {
            acts = activityMapper.selectList(new LambdaQueryWrapper<FlashActivity>()
                    .eq(FlashActivity::getStatus, 1)
                    .eq(FlashActivity::getEnabled, 1)
                    .orderByAsc(FlashActivity::getId));
        } catch (Exception e) {
            log.debug("[flash] 活动查询失败：{}", e.getMessage());
            return out;
        }
        for (FlashActivity a : acts) {
            List<FlashItem> items;
            try {
                items = itemMapper.selectList(new LambdaQueryWrapper<FlashItem>()
                        .eq(FlashItem::getActivityId, a.getId())
                        .eq(FlashItem::getStatus, 1)
                        .orderByAsc(FlashItem::getId));
            } catch (Exception e) {
                continue;
            }
            for (FlashItem it : items) {
                Map<String, Object> m = new HashMap<>();
                m.put("activityId", a.getId());
                m.put("activityTitle", a.getTitle());
                m.put("startAt", a.getStartAt() == null ? null : a.getStartAt().toString());
                m.put("endAt", a.getEndAt() == null ? null : a.getEndAt().toString());
                m.put("itemId", it.getId());
                m.put("itemName", it.getItemName());
                m.put("shopId", it.getShopId());
                m.put("dishId", it.getDishId());
                m.put("originPrice", it.getOriginPrice());
                m.put("flashPrice", it.getFlashPrice());
                Integer remain = null;
                try {
                    remain = inventory.remaining(it.getId(), a.getRound() == null ? 1 : a.getRound());
                } catch (Exception e) {
                    log.debug("[flash] 读剩余库存失败 itemId={}：{}", it.getId(), e.getMessage());
                }
                m.put("remaining", remain == null ? 0 : remain);
                m.put("preloaded", remain != null);
                out.add(m);
            }
        }
        return out;
    }

    public String resultOf(String token) {
        String v = cacheService.get(resultKey(token));
        return v == null ? "NOT_FOUND" : v;
    }

    public void setResult(String token, String status) {
        cacheService.set(resultKey(token), status, props.getResultTtlSeconds());
    }

    private Map<String, Object> fail(long code, String msg) {
        Map<String, Object> m = new HashMap<>();
        m.put("status", "REJECTED");
        m.put("code", code);
        m.put("msg", msg);
        return m;
    }

    private String resultKey(String txId) {
        return props.getRedisPrefix() + "result:" + txId;
    }
}
