package com.carl.mall.order.flash;

import com.carl.mall.common.constant.CommonConstant;
import com.carl.mall.common.result.Result;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 用户端秒杀接口，统一前缀 /order/flash/**（网关 /api/order/flash/** 单独限流）。
 * 路径参数是 itemId（报名项），不是 activityId。
 */
@RestController
@RequestMapping("/order/flash")
@RequiredArgsConstructor
public class FlashController {

    private final FlashGrabService grabService;

    /** 已开启活动下的商品聚合列表（未开启的活动与未生效的报名项一律不可见） */
    @GetMapping("/activities")
    public Result<List<Map<String, Object>>> activities() {
        return Result.ok(grabService.activities());
    }

    /** 抢购：成功只返回 QUEUEING 资格令牌，不代表订单已生成；addressId 供异步落单使用 */
    @PostMapping("/{itemId}/grab")
    public Result<Map<String, Object>> grab(
            @PathVariable("itemId") Long itemId,
            @RequestHeader(CommonConstant.HEADER_USER_ID) Long userId,
            @RequestBody(required = false) Map<String, Object> body) {
        Long addressId = body == null || body.get("addressId") == null
                ? null : Long.valueOf(String.valueOf(body.get("addressId")));
        return Result.ok(grabService.grab(userId, itemId, addressId));
    }

    /** 结果查询：WS 推送失败时的轮询兜底通道 */
    @GetMapping("/result/{token}")
    public Result<Map<String, Object>> result(@PathVariable("token") String token) {
        return Result.ok(Map.of("token", token, "status", grabService.resultOf(token)));
    }
}
