package com.carl.mall.order.flash.controller;

import com.carl.mall.common.constant.CommonConstant;
import com.carl.mall.common.constant.RoleBitmask;
import com.carl.mall.common.exception.BizException;
import com.carl.mall.common.result.Result;
import com.carl.mall.common.result.ResultCode;
import com.carl.mall.order.flash.dto.FlashActivityDTO;
import com.carl.mall.order.flash.dto.FlashItemDTO;
import com.carl.mall.order.flash.dto.FlashItemSignupDTO;
import com.carl.mall.order.flash.service.FlashActivityService;
import com.carl.mall.order.flash.service.FlashItemService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 神抢手商家端接口
 */
@RestController
@RequestMapping("/flash/merchant")
public class FlashMerchantController {

    private final FlashItemService itemService;
    private final FlashActivityService activityService;

    public FlashMerchantController(FlashItemService itemService, FlashActivityService activityService) {
        this.itemService = itemService;
        this.activityService = activityService;
    }

    /** 报名：选本店真实 dish + 真实优惠 + 真实库存 */
    @PostMapping("/item")
    public Result<Long> signup(
            @RequestHeader(CommonConstant.HEADER_USER_ID) Long userId,
            @RequestHeader(value = CommonConstant.HEADER_USER_ROLES, defaultValue = "2") long roles,
            @RequestBody FlashItemSignupDTO dto) {
        requireShop(roles);
        if (dto.getShopId() == null) {
            throw new BizException("店铺ID必填");
        }
        // shopId 由前端携带；后端在 signup 内做菜品归属校验(dishBelongsToShop)兜底防越权
        return Result.ok(itemService.signup(dto.getShopId(), dto));
    }

    /** 我的报名项 */
    @GetMapping("/items")
    public Result<List<FlashItemDTO>> myItems(
            @RequestHeader(CommonConstant.HEADER_USER_ID) Long userId,
            @RequestHeader(value = CommonConstant.HEADER_USER_ROLES, defaultValue = "2") long roles,
            @RequestParam Long shopId) {
        requireShop(roles);
        return Result.ok(itemService.myItems(shopId));
    }

    /** 可报名活动列表（草稿/已发布/进行中，供商家下拉选择报名） */
    @GetMapping("/activities")
    public Result<List<FlashActivityDTO>> activities(
            @RequestHeader(value = CommonConstant.HEADER_USER_ROLES, defaultValue = "2") long roles) {
        requireShop(roles);
        return Result.ok(activityService.list());
    }

    /** 改库存/优惠（仅活动未开启前） */
    @PostMapping("/item/update")
    public Result<Void> update(
            @RequestHeader(CommonConstant.HEADER_USER_ID) Long userId,
            @RequestHeader(value = CommonConstant.HEADER_USER_ROLES, defaultValue = "2") long roles,
            @RequestBody FlashItemSignupDTO dto) {
        requireShop(roles);
        if (dto.getShopId() == null) {
            throw new BizException("店铺ID必填");
        }
        itemService.update(dto.getShopId(), dto);
        return Result.ok();
    }

    private void requireShop(long roles) {
        if (!RoleBitmask.has(roles, RoleBitmask.SHOP)) {
            throw new BizException(ResultCode.FORBIDDEN, "无权限");
        }
    }
}
