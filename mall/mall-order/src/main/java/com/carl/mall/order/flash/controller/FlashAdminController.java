package com.carl.mall.order.flash.controller;

import com.carl.mall.common.constant.CommonConstant;
import com.carl.mall.common.constant.RoleBitmask;
import com.carl.mall.common.exception.BizException;
import com.carl.mall.common.result.Result;
import com.carl.mall.common.result.ResultCode;
import com.carl.mall.order.flash.dto.FlashActivityDTO;
import com.carl.mall.order.flash.dto.FlashItemDTO;
import com.carl.mall.order.flash.service.FlashActivityService;
import com.carl.mall.order.flash.service.FlashItemService;
import com.carl.mall.order.flash.service.FlashReconcileTask;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 神抢手管理端接口（活动生命周期 + 看板 + 对账）
 */
@RestController
@RequestMapping("/flash/admin")
public class FlashAdminController {

    private final FlashActivityService activityService;
    private final FlashItemService itemService;
    @Autowired(required = false)
    private FlashReconcileTask reconcileTask;

    public FlashAdminController(FlashActivityService activityService, FlashItemService itemService) {
        this.activityService = activityService;
        this.itemService = itemService;
    }

    @PostMapping("/activity")
    public Result<Long> create(
            @RequestHeader(CommonConstant.HEADER_USER_ID) Long adminId,
            @RequestHeader(value = CommonConstant.HEADER_USER_ROLES, defaultValue = "8") long roles,
            @RequestBody @Valid FlashActivityDTO dto) {
        requireAdmin(roles);
        return Result.ok(activityService.create(dto, adminId));
    }

    @PostMapping("/activity/{id}/publish")
    public Result<Void> publish(
            @PathVariable Long id,
            @RequestHeader(value = CommonConstant.HEADER_USER_ROLES, defaultValue = "8") long roles) {
        requireAdmin(roles);
        activityService.publish(id, null);
        return Result.ok();
    }

    @PostMapping("/activity/{id}/open")
    public Result<Void> open(
            @PathVariable Long id,
            @RequestHeader(CommonConstant.HEADER_USER_ID) Long adminId,
            @RequestHeader(value = CommonConstant.HEADER_USER_ROLES, defaultValue = "8") long roles) {
        requireAdmin(roles);
        activityService.open(id, adminId);
        return Result.ok();
    }

    @PostMapping("/activity/{id}/close")
    public Result<Void> close(
            @PathVariable Long id,
            @RequestHeader(value = CommonConstant.HEADER_USER_ROLES, defaultValue = "8") long roles) {
        requireAdmin(roles);
        activityService.close(id);
        return Result.ok();
    }

    @PostMapping("/activity/{id}/settle")
    public Result<Void> settle(
            @PathVariable Long id,
            @RequestHeader(value = CommonConstant.HEADER_USER_ROLES, defaultValue = "8") long roles) {
        requireAdmin(roles);
        activityService.settle(id);
        return Result.ok();
    }

    @GetMapping("/activities")
    public Result<List<FlashActivityDTO>> list(
            @RequestHeader(value = CommonConstant.HEADER_USER_ROLES, defaultValue = "8") long roles) {
        requireAdmin(roles);
        return Result.ok(activityService.list());
    }

    @GetMapping("/activity/{id}/items")
    public Result<List<FlashItemDTO>> items(
            @PathVariable Long id,
            @RequestHeader(value = CommonConstant.HEADER_USER_ROLES, defaultValue = "8") long roles) {
        requireAdmin(roles);
        return Result.ok(itemService.listByActivityForAdmin(id));
    }

    @PostMapping("/item/{itemId}/audit")
    public Result<Void> audit(
            @PathVariable Long itemId,
            @RequestHeader(value = CommonConstant.HEADER_USER_ROLES, defaultValue = "8") long roles,
            @RequestParam boolean pass) {
        requireAdmin(roles);
        itemService.audit(itemId, pass);
        return Result.ok();
    }

    @PostMapping("/reconcile")
    public Result<Void> reconcile(
            @RequestHeader(value = CommonConstant.HEADER_USER_ROLES, defaultValue = "8") long roles) {
        requireAdmin(roles);
        if (reconcileTask != null) {
            reconcileTask.reconcile();
        }
        return Result.ok();
    }

    private void requireAdmin(long roles) {
        if (!RoleBitmask.has(roles, RoleBitmask.ADMIN)) {
            throw new BizException(ResultCode.FORBIDDEN, "无权限");
        }
    }
}
