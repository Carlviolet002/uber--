package com.carl.mall.order.flash;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.carl.mall.order.flash.config.FlashProperties;
import com.carl.mall.order.flash.entity.FlashActivity;
import com.carl.mall.order.flash.entity.FlashItem;
import com.carl.mall.order.flash.entity.FlashStock;
import com.carl.mall.order.flash.mapper.FlashActivityMapper;
import com.carl.mall.order.flash.mapper.FlashItemMapper;
import com.carl.mall.order.flash.mapper.FlashStockMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 预热：扫「已开启(status=1)」活动下的「已生效(status=1)」报名项，逐个按 item 预热。
 * Redis 侧 SET NX 保证幂等，重启兜底直接复用本方法即可。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FlashActivityService {

    private final FlashActivityMapper activityMapper;
    private final FlashItemMapper itemMapper;
    private final FlashStockMapper stockMapper;
    private final FlashInventory inventory;
    private final FlashProperties props;

    @Scheduled(fixedDelayString = "${mall.flash.preload-interval-ms:5000}",
            initialDelayString = "${mall.flash.preload-initial-delay-ms:3000}")
    public void preloadUpcoming() {
        if (!props.isEnabled()) return;
        try {
            LocalDateTime now = LocalDateTime.now();
            LocalDateTime deadline = now.plusSeconds(props.getPreloadAheadSeconds());
            List<FlashActivity> acts = activityMapper.selectList(new LambdaQueryWrapper<FlashActivity>()
                    .eq(FlashActivity::getStatus, 1)
                    .eq(FlashActivity::getEnabled, 1)
                    .le(FlashActivity::getStartAt, deadline)
                    .gt(FlashActivity::getEndAt, now));
            for (FlashActivity a : acts) {
                List<FlashItem> items = itemMapper.selectList(new LambdaQueryWrapper<FlashItem>()
                        .eq(FlashItem::getActivityId, a.getId())
                        .eq(FlashItem::getStatus, 1));
                for (FlashItem item : items) {
                    FlashStock st = stockMapper.selectById(item.getId());
                    if (st != null && st.getStock() != null) {
                        inventory.preload(a, item, st.getStock(), ttlSeconds(a));
                    }
                }
            }
        } catch (Exception e) {
            log.debug("[flash] 预热扫描跳过：{}", e.getMessage());
        }
    }

    /** 启动兜底：SET NX / initialized 判断已保证不会重置已抢库存 */
    public void restoreOnStartup() {
        preloadUpcoming();
    }

    private long ttlSeconds(FlashActivity a) {
        long remain = Duration.between(LocalDateTime.now(), a.getEndAt()).getSeconds();
        return Math.max(60L, remain + props.getTtlExtraMinutes() * 60L);
    }
}
