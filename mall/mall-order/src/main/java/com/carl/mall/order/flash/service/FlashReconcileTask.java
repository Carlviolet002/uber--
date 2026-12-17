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
 * 对账任务：按分片抢购流水汇总业务库快照，差异只告警
 */
@Slf4j
@Component
@ConditionalOnProperty(name = "mall.mock.enabled", havingValue = "false")
public class FlashReconcileTask {

    private final FlashActivityMapper activityMapper;
    private final FlashItemMapper itemMapper;
    private final FlashStockMapper stockMapper;
    private final FlashInventory inventory;
    @org.springframework.beans.factory.annotation.Autowired
    private com.carl.mall.order.flash.mapper.FlashGrabLogMapper grabs;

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
                    Long current = inventory.getAvailable(item.getId());
                    Integer redisAvail = current == null ? null : current.intValue();
                    int sold = Math.toIntExact(java.util.Objects.requireNonNullElse(grabs.quantity(item.getId(), 1), 0L));
                    int pending = Math.toIntExact(java.util.Objects.requireNonNullElse(grabs.quantity(item.getId(), 0), 0L));
                    int available = stock.getTotal() - sold;
                    if (available < pending) {
                        log.warn("库存基线不匹配，跳过快照更新 item={}", item.getId());
                        continue;
                    }
                    if (sold != stock.getSold() || available != stock.getAvailable()) {
                        stockMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<FlashStock>()
                                .eq(FlashStock::getItemId, item.getId()).eq(FlashStock::getVersion, stock.getVersion())
                                .set(FlashStock::getAvailable, available).set(FlashStock::getSold, sold)
                                .setSql("version=version+1"));
                    }
                    if (redisAvail == null && inventory.isOpen(item.getId())) {
                        inventory.warmup(item.getId(), FlashStockWarmup.remaining(stock.getTotal(),
                                grabs.reserved(item.getId())));
                    } else if (redisAvail == null || redisAvail != available - pending) {
                        log.warn("库存差异 item={} redis={} sold={} pending={}",item.getId(),redisAvail,sold,pending);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("[flash-reconcile] 对账异常: {}", e.getMessage());
        }
    }
}
