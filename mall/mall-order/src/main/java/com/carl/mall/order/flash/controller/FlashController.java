package com.carl.mall.order.flash.controller;

import com.carl.mall.common.constant.CommonConstant;
import com.carl.mall.common.constant.RoleBitmask;
import com.carl.mall.common.exception.BizException;
import com.carl.mall.common.result.Result;
import com.carl.mall.common.result.ResultCode;
import com.carl.mall.order.flash.dto.FlashActivityDTO;
import com.carl.mall.order.flash.dto.FlashItemDTO;
import com.carl.mall.order.flash.dto.FlashMenuVO;
import com.carl.mall.order.flash.dto.FlashOrderResult;
import com.carl.mall.order.flash.dto.GrabRequest;
import com.carl.mall.order.flash.dto.GrabResult;
import com.carl.mall.order.flash.service.FlashActivityService;
import com.carl.mall.order.flash.service.FlashGrabService;
import com.carl.mall.order.flash.service.FlashItemService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 神抢手用户端接口
 */
@RestController
@RequestMapping("/flash")
public class FlashController {

    private final FlashGrabService grabService;
    private final FlashActivityService activityService;
    private final FlashItemService itemService;

    public FlashController(FlashGrabService grabService,
                          FlashActivityService activityService,
                          FlashItemService itemService) {
        this.grabService = grabService;
        this.activityService = activityService;
        this.itemService = itemService;
    }

    /** 进行中的活动列表 */
    @GetMapping("/activities")
    public Result<List<FlashActivityDTO>> activities(
            @RequestHeader(value = CommonConstant.HEADER_USER_ROLES, defaultValue = "1") long roles) {
        requireUser(roles);
        return Result.ok(activityService.listOngoing());
    }

    /**
     * 秒杀菜单静态层（CDN 可缓存）：只含菜品名/价格/限购/总数等静态字段，
     * 不含实时库存。动态库存由 WS 订阅推送。前端优先走本接口，未命中缓存也可回源。
     *
     * <p>公开接口（不做登录/角色校验）：菜单是纯商品信息，不含任何用户数据。
     * 若要求登录才可访问，nginx 的 CDN 预热与未登录浏览都会 401，
     * 动静分离/CDN 收益无法成立。抢购类接口（/grab、/grab/result）仍严格鉴权。
     */
    @GetMapping("/menu")
    public Result<List<FlashMenuVO>> menu(@RequestParam Long activityId) {
        return Result.ok(itemService.listMenuByActivity(activityId));
    }

    /** 活动下的真实菜品项（含实时库存）——保留兼容，WS 不可用时可降级轮询 */
    @GetMapping("/items")
    public Result<List<FlashItemDTO>> items(
            @RequestHeader(value = CommonConstant.HEADER_USER_ROLES, defaultValue = "1") long roles,
            @RequestParam Long activityId) {
        requireUser(roles);
        return Result.ok(itemService.listByActivity(activityId));
    }

    /** 抢购（核心，快路径） */
    @PostMapping("/grab")
    public Result<GrabResult> grab(
            @RequestHeader(CommonConstant.HEADER_USER_ID) Long userId,
            @RequestHeader(value = CommonConstant.HEADER_USER_ROLES, defaultValue = "1") long roles,
            @RequestBody @Valid GrabRequest req) {
        requireUser(roles);
        return Result.ok(grabService.grab(userId, req));
    }

    /** 抢购结果查询（WS 降级轮询） */
    @GetMapping("/grab/result")
    public Result<FlashOrderResult> result(
            @RequestHeader(CommonConstant.HEADER_USER_ID) Long userId,
            @RequestHeader(value = CommonConstant.HEADER_USER_ROLES, defaultValue = "1") long roles,
            @RequestParam String idempotentKey) {
        requireUser(roles);
        return Result.ok(grabService.queryResult(userId, idempotentKey));
    }

    private void requireUser(long roles) {
        if (!RoleBitmask.has(roles, RoleBitmask.USER)) {
            throw new BizException(ResultCode.FORBIDDEN, "无权限");
        }
    }
}
