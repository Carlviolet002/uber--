package com.carl.mall.order.flash;

import com.carl.mall.order.flash.entity.FlashActivity;
import com.carl.mall.order.flash.entity.FlashItem;
import com.carl.mall.order.flash.entity.FlashStock;
import com.carl.mall.order.flash.mapper.FlashActivityMapper;
import com.carl.mall.order.flash.mapper.FlashItemMapper;
import com.carl.mall.order.flash.mapper.FlashStockMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 平台预置种子：1 个已开启活动 + 3 个分属不同商家的报名项。
 * 双模共用、幂等（活动表为空才播种）；real 忘跑 010 时只告警不影响启动。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FlashSeedService {

    private final FlashActivityMapper activityMapper;
    private final FlashItemMapper itemMapper;
    private final FlashStockMapper stockMapper;

    public void seed() {
        try {
            if (activityMapper.selectCount(null) > 0) return;
            LocalDateTime now = LocalDateTime.now();

            FlashActivity a = new FlashActivity();
            a.setId(1L);
            a.setTitle("神抢手 · 周三专场");
            a.setRound(1);
            a.setLimitPerUser(1);
            a.setStartAt(now.minusMinutes(5));
            a.setEndAt(now.plusHours(2));
            a.setStatus(1);      // 已开启：用户端与商家端可见
            a.setEnabled(1);
            activityMapper.insert(a);

            seedItem(1L, 1L, 1L, "招牌麻辣烫（秒杀）", "8.80", "5.90", 60);
            seedItem(1L, 2L, 4L, "番茄鸡蛋盖饭（秒杀）", "12.00", "8.90", 50);
            seedItem(1L, 3L, 7L, "香辣鸡腿堡（秒杀）", "13.90", "9.90", 40);
            log.info("[flash] 种子初始化完成：1 场活动 + 3 个商家报名项（status=1 已开启）");
        } catch (Exception e) {
            log.warn("[flash] 种子跳过（real 模式请先执行 sql/010_flash_item.sql）：{}", e.getMessage());
        }
    }

    private void seedItem(Long activityId, Long shopId, Long dishId,
                          String name, String origin, String flash, int stock) {
        FlashItem item = new FlashItem();
        item.setActivityId(activityId);
        item.setShopId(shopId);
        item.setDishId(dishId);
        item.setItemName(name);
        item.setOriginPrice(new BigDecimal(origin));
        item.setFlashPrice(new BigDecimal(flash));
        item.setAuditStatus(1);   // 当前不审核，提交即通过
        item.setStatus(1);
        itemMapper.insert(item);  // AUTO_INCREMENT 回填 id

        FlashStock s = new FlashStock();
        s.setItemId(item.getId());
        s.setStock(stock);
        s.setVersion(0);
        stockMapper.insert(s);
    }
}
