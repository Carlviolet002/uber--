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
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 对账任务：Redis 与 DB 库存一致性修复 + 僵尸抢单回收
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "mall.mock.enabled", havingValue = "false")
public class FlashReconcileTask {

    private final FlashActivityMapper activityMapper;
    private final FlashItemMapper itemMapper;
    private final FlashStockMapper stockMapper;
    private final FlashInventory inventory;

    public FlashReconcileTask(FlashActivityMapper activityMapper,
                             FlashItemMapper itemMapper,
                             FlashStockMapper stockMapper,
                             FlashInventory inventory) {
        this.activityMapper = activityMapper;
        this.itemMapper = itemMapper;
        this.stockMapper = stockMapper;
        this.inventory = inventory;
    }

    @Scheduled(cron = "${mall.flash.reconcile-cron:0/30 * * * * ?}")
    public void reconcile() {
        try {
            List<FlashActivity> acts = activityMapper.selectList(
                    new LambdaQueryWrapper<FlashActivity>().eq(FlashActivity::getStatus, 2)
                            .eq(FlashActivity::getDeleted, 0));
            for (FlashActivity act : acts) {
                List<FlashItem> items = itemMapper.selectList(
                        new LambdaQueryWrapper<FlashItem>().eq(FlashItem::getActivityId, act.getId())
                                .eq(FlashItem::getStatus, 1));
                for (FlashItem item : items) {
                    FlashStock stock = stockMapper.selectOne(
                            new LambdaQueryWrapper<FlashStock>().eq(FlashStock::getItemId, item.getId()));
                    if (stock == null) {
                        continue;
                    }
                    Integer redisAvail = inventory.getAvailable(item.getId()) == null
                            ? null : inventory.getAvailable(item.getId()).intValue();
                    // DB 一致性：available 应 = total - sold
                    int expectAvail = (stock.getTotal() == null ? 0 : stock.getTotal())
                            - (stock.getSold() == null ? 0 : stock.getSold());
                    int sold = stock.getSold() == null ? 0 : stock.getSold();
                    // Redis 缺失 或 与 DB 期望不符 都要校准，避免"库存永为 0"。
                    // sold==0（无真实扣减）时以 DB 为准重建；sold>0 时仅在 Redis 掉到 0 但 DB 仍有余量时重建，
                    // 避免覆盖正常并发扣减的中间值。
                    if (redisAvail == null || (sold == 0 && redisAvail != expectAvail)
                            || (sold > 0 && redisAvail == 0 && expectAvail > 0)) {
                        inventory.warmup(item.getId(), expectAvail);
                        log.warn("[flash-reconcile] 校准库存 item={} redis={} -> db期望={} (sold={})",
                                item.getId(), redisAvail, expectAvail, sold);
                    }
                    if (expectAvail != (stock.getAvailable() == null ? 0 : stock.getAvailable())) {
                        stock.setAvailable(expectAvail);
                        stockMapper.updateById(stock);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("[flash-reconcile] 对账异常: {}", e.getMessage());
        }
    }
}
