package com.carl.mall.order.flash.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.carl.mall.order.entity.Order;
import com.carl.mall.order.flash.entity.FlashGrabLog;
import com.carl.mall.order.flash.mapper.FlashGrabLogMapper;
import com.carl.mall.order.service.OutboxService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import java.util.Map;

/** 抢购流水同时作为分片库存流水。0 预占，1 成交，2 下单失败，3 已撤销。 */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class FlashSettlement {
    private final FlashGrabLogMapper grabs;
    private final OutboxService outbox;

    public void complete(Order order, String key) {
        int changed = grabs.update(null, new LambdaUpdateWrapper<FlashGrabLog>()
                .eq(FlashGrabLog::getUserId, order.getUserId()).eq(FlashGrabLog::getIdempotentKey,key)
                .eq(FlashGrabLog::getItemId,order.getActivityItemId()).eq(FlashGrabLog::getStatus,0)
                .set(FlashGrabLog::getOrderNo,order.getOrderNo()).set(FlashGrabLog::getStatus,1));
        if (changed != 1) throw new IllegalStateException("秒杀流水不在预占状态");
    }

    public void reverse(Order order) {
        var row = grabs.selectOne(new LambdaQueryWrapper<FlashGrabLog>()
                .eq(FlashGrabLog::getUserId,order.getUserId()).eq(FlashGrabLog::getOrderNo,order.getOrderNo()));
        if (row == null || grabs.update(null, new LambdaUpdateWrapper<FlashGrabLog>()
                .eq(FlashGrabLog::getUserId,order.getUserId()).eq(FlashGrabLog::getId,row.getId())
                .eq(FlashGrabLog::getStatus,1).set(FlashGrabLog::getStatus,3)) != 1) {
            throw new IllegalStateException("秒杀流水无法撤销");
        }
        refund(row, order.getOrderNo());
    }

    public void refund(FlashGrabLog row, String no) {
        outbox.enqueue("stock.refund",Map.of("item",row.getItemId().toString(),"user",row.getUserId().toString(),
                "qty",row.getNum(),"ref",row.getId().toString()),0L,row.getUserId(),
                com.carl.mall.order.sharding.TradeRoute.slot(row.getUserId(), true),no);
    }
}
