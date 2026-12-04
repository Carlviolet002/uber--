package com.carl.mall.order.flash.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.carl.mall.order.flash.entity.FlashActivity;
import com.carl.mall.order.flash.entity.FlashItem;
import com.carl.mall.order.flash.entity.FlashStock;
import com.carl.mall.order.flash.mapper.FlashActivityMapper;
import com.carl.mall.order.flash.mapper.FlashItemMapper;
import com.carl.mall.order.flash.mapper.FlashStockMapper;
import com.carl.mall.order.flash.service.inventory.FlashInventory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 库存预热：开启活动时 / 服务重启时，把真实库存账本同步到 Redis
 */
@Slf4j
@Service
public class FlashStockWarmup implements CommandLineRunner {

    private final FlashItemMapper itemMapper;
    private final FlashStockMapper stockMapper;
    private final FlashInventory inventory;
    private final FlashActivityMapper activityMapper;
    private final boolean mockEnabled;

    public FlashStockWarmup(FlashItemMapper itemMapper,
                           FlashStockMapper stockMapper,
                           FlashInventory inventory,
                           FlashActivityMapper activityMapper,
                           @Value("${mall.mock.enabled:false}") boolean mockEnabled) {
        this.itemMapper = itemMapper;
        this.stockMapper = stockMapper;
        this.inventory = inventory;
        this.activityMapper = activityMapper;
        this.mockEnabled = mockEnabled;
    }

    /** 预热单个活动下所有已上架项 */
    public void warmupActivity(Long activityId) {
        List<FlashItem> items = itemMapper.selectList(
                new LambdaQueryWrapper<FlashItem>().eq(FlashItem::getActivityId, activityId)
                        .eq(FlashItem::getStatus, 1));
        for (FlashItem item : items) {
            FlashStock stock = stockMapper.selectOne(
                    new LambdaQueryWrapper<FlashStock>().eq(FlashStock::getItemId, item.getId()));
            int available = stock == null ? 0 : (stock.getAvailable() == null ? 0 : stock.getAvailable());
            inventory.warmup(item.getId(), available);
        }
        log.info("[flash-warmup] 活动 {} 预热完成，共 {} 项", activityId, items.size());
    }

    @Override
    public void run(String... args) {
        if (mockEnabled) {
            return; // mock 模式无 Redis，不预热
        }
        try {
            List<FlashActivity> acts = activityMapper.selectList(
                    new LambdaQueryWrapper<FlashActivity>().eq(FlashActivity::getStatus, 2)
                            .eq(FlashActivity::getDeleted, 0));
            for (FlashActivity act : acts) {
                warmupActivity(act.getId());
            }
            log.info("[flash-warmup] 启动预热完成，进行中活动 {} 个", acts.size());
        } catch (Exception e) {
            log.warn("[flash-warmup] 启动预热失败（可忽略，开启活动时仍会预热）: {}", e.getMessage());
        }
    }
}
