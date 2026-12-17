package com.carl.mall.order.flash.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.carl.mall.common.exception.BizException;
import com.carl.mall.order.flash.dto.FlashActivityDTO;
import com.carl.mall.order.flash.entity.FlashActivity;
import com.carl.mall.order.flash.entity.FlashItem;
import com.carl.mall.order.flash.mapper.FlashActivityMapper;
import com.carl.mall.order.flash.mapper.FlashItemMapper;
import com.carl.mall.order.flash.service.inventory.FlashInventory;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * 神抢手活动生命周期（管理端控制）
 */
@Slf4j
@Service
public class FlashActivityService {

    private final FlashActivityMapper activityMapper;
    private final FlashItemMapper itemMapper;
    private final FlashInventory inventory;
    private final FlashStockWarmup warmup;

    public FlashActivityService(FlashActivityMapper activityMapper,
                               FlashItemMapper itemMapper,
                               FlashInventory inventory,
                               FlashStockWarmup warmup) {
        this.activityMapper = activityMapper;
        this.itemMapper = itemMapper;
        this.inventory = inventory;
        this.warmup = warmup;
    }

    public Long create(FlashActivityDTO dto, Long adminId) {
        FlashActivity a = new FlashActivity();
        a.setTitle(dto.getTitle());
        a.setCover(dto.getCover());
        a.setStartTime(dto.getStartTime());
        a.setEndTime(dto.getEndTime());
        a.setStatus(0);
        a.setPublishedBy(adminId);
        a.setDeleted(0);
        activityMapper.insert(a);
        return a.getId();
    }

    public void publish(Long id, Long adminId) {
        FlashActivity a = require(id, 0);
        a.setStatus(1);
        a.setPublishedBy(adminId);
        activityMapper.updateById(a);
    }

    @org.springframework.transaction.annotation.Transactional
    public void open(Long id, Long adminId) {
        FlashActivity a = require(id, 1);
        a.setStatus(2);
        a.setOpenBy(adminId);
        activityMapper.updateById(a);
        // 预热库存到 Redis + 标记开启
        warmup.warmupActivity(id);
    }

    public void close(Long id) {
        FlashActivity a = require(id, 2);
        a.setStatus(3);
        activityMapper.updateById(a);
        // 关闭所有项
        List<FlashItem> items = itemMapper.selectList(
                new LambdaQueryWrapper<FlashItem>().eq(FlashItem::getActivityId, id));
        for (FlashItem item : items) {
            inventory.markOpen(item.getId(), false);
        }
    }

    public void settle(Long id) {
        FlashActivity a = require(id, 3);
        a.setStatus(4);
        activityMapper.updateById(a);
    }

    public List<FlashActivityDTO> list() {
        List<FlashActivity> acts = activityMapper.selectList(
                new LambdaQueryWrapper<FlashActivity>().eq(FlashActivity::getDeleted, 0)
                        .orderByDesc(FlashActivity::getCreateTime));
        List<FlashActivityDTO> dtos = new ArrayList<>();
        for (FlashActivity a : acts) {
            dtos.add(toDTO(a));
        }
        return dtos;
    }

    public List<FlashActivityDTO> listOngoing() {
        List<FlashActivity> acts = activityMapper.selectList(
                new LambdaQueryWrapper<FlashActivity>().eq(FlashActivity::getStatus, 2)
                        .eq(FlashActivity::getDeleted, 0));
        List<FlashActivityDTO> dtos = new ArrayList<>();
        for (FlashActivity a : acts) {
            dtos.add(toDTO(a));
        }
        return dtos;
    }

    public FlashActivityDTO detail(Long id) {
        return toDTO(require(id, null));
    }

    public FlashActivity get(Long id) {
        return require(id, null);
    }

    private FlashActivity require(Long id, Integer expectStatus) {
        FlashActivity a = activityMapper.selectById(id);
        if (a == null || a.getDeleted() == 1) {
            throw new BizException("活动不存在");
        }
        if (expectStatus != null && !expectStatus.equals(a.getStatus())) {
            throw new BizException("活动状态不正确，无法执行该操作");
        }
        return a;
    }

    private FlashActivityDTO toDTO(FlashActivity a) {
        FlashActivityDTO d = new FlashActivityDTO();
        d.setId(a.getId());
        d.setTitle(a.getTitle());
        d.setCover(a.getCover());
        d.setStatus(a.getStatus());
        d.setStartTime(a.getStartTime());
        d.setEndTime(a.getEndTime());
        return d;
    }
}
