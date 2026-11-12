package com.carl.mall.order.flash;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.carl.mall.common.constant.CommonConstant;
import com.carl.mall.common.constant.RoleBitmask;
import com.carl.mall.common.exception.BizException;
import com.carl.mall.common.result.Result;
import com.carl.mall.order.flash.entity.FlashActivity;
import com.carl.mall.order.flash.entity.FlashItem;
import com.carl.mall.order.flash.mapper.FlashActivityMapper;
import com.carl.mall.order.flash.mapper.FlashItemMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 管理端「活动管理」：创建 / 开启 / 关闭 / 查看报名统计。
 * 开启是可见性硬门槛：只有 status=1 的活动用户端与商家端才查得到。
 */
@RestController
@RequestMapping("/order/flash/admin")
@RequiredArgsConstructor
public class FlashAdminController {

    private final FlashActivityMapper activityMapper;
    private final FlashItemMapper itemMapper;

    private void checkAdmin(long roles) {
        if (!RoleBitmask.has(roles, RoleBitmask.ADMIN)) {
            throw new BizException(403, "无权限");
        }
    }

    @GetMapping("/activities")
    public Result<List<Map<String, Object>>> activities(
            @RequestHeader(CommonConstant.HEADER_USER_ROLES) long roles) {
        checkAdmin(roles);
        List<FlashActivity> acts = activityMapper.selectList(
                new LambdaQueryWrapper<FlashActivity>().orderByDesc(FlashActivity::getId));
        List<Map<String, Object>> out = new ArrayList<>();
        for (FlashActivity a : acts) {
            Map<String, Object> m = new HashMap<>();
            m.put("id", a.getId());
            m.put("title", a.getTitle());
            m.put("round", a.getRound());
            m.put("startAt", a.getStartAt() == null ? null : a.getStartAt().toString());
            m.put("endAt", a.getEndAt() == null ? null : a.getEndAt().toString());
            m.put("status", a.getStatus());
            m.put("enabled", a.getEnabled());
            Long cnt = itemMapper.selectCount(new LambdaQueryWrapper<FlashItem>()
                    .eq(FlashItem::getActivityId, a.getId())
                    .eq(FlashItem::getStatus, 1));
            m.put("itemCount", cnt == null ? 0 : cnt);
            out.add(m);
        }
        return Result.ok(out);
    }

    @PostMapping("/activities")
    public Result<Map<String, Object>> create(
            @RequestHeader(CommonConstant.HEADER_USER_ROLES) long roles,
            @RequestBody Map<String, Object> body) {
        checkAdmin(roles);
        FlashActivity a = new FlashActivity();
        a.setId(System.currentTimeMillis());
        a.setTitle(String.valueOf(body.getOrDefault("title", "神抢手")));
        a.setRound(body.get("round") == null ? 1 : Integer.parseInt(String.valueOf(body.get("round"))));
        a.setLimitPerUser(body.get("limitPerUser") == null ? 1
                : Integer.parseInt(String.valueOf(body.get("limitPerUser"))));
        a.setStartAt(body.get("startAt") == null ? LocalDateTime.now()
                : LocalDateTime.parse(String.valueOf(body.get("startAt"))));
        a.setEndAt(body.get("endAt") == null ? LocalDateTime.now().plusHours(2)
                : LocalDateTime.parse(String.valueOf(body.get("endAt"))));
        a.setStatus(0);   // 创建后默认未开启，需显式开启
        a.setEnabled(1);
        activityMapper.insert(a);
        return Result.ok(Map.of("id", a.getId(), "status", 0));
    }

    /** 开启：用户端与商家端立即可见；预热由定时任务扫描自动完成 */
    @PutMapping("/activities/{id}/open")
    public Result<Void> open(@RequestHeader(CommonConstant.HEADER_USER_ROLES) long roles,
                             @PathVariable("id") Long id) {
        checkAdmin(roles);
        FlashActivity a = activityMapper.selectById(id);
        if (a == null) throw new BizException("活动不存在");
        a.setStatus(1);
        activityMapper.updateById(a);
        return Result.ok();
    }

    @PutMapping("/activities/{id}/close")
    public Result<Void> close(@RequestHeader(CommonConstant.HEADER_USER_ROLES) long roles,
                              @PathVariable("id") Long id) {
        checkAdmin(roles);
        FlashActivity a = activityMapper.selectById(id);
        if (a == null) throw new BizException("活动不存在");
        a.setStatus(2);
        activityMapper.updateById(a);
        return Result.ok();
    }

    @GetMapping("/activities/{id}/items")
    public Result<List<FlashItem>> items(@RequestHeader(CommonConstant.HEADER_USER_ROLES) long roles,
                                         @PathVariable("id") Long id) {
        checkAdmin(roles);
        return Result.ok(itemMapper.selectList(new LambdaQueryWrapper<FlashItem>()
                .eq(FlashItem::getActivityId, id)
                .orderByAsc(FlashItem::getShopId)));
    }
}
