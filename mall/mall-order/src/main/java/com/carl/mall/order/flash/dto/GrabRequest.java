package com.carl.mall.order.flash.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 抢购入参
 */
@Data
public class GrabRequest {
    @NotNull(message = "活动项ID必填")
    private Long activityItemId;
    @NotNull(message = "数量必填")
    @Min(1)
    private Integer num = 1;
    @NotBlank(message = "幂等键必填")
    private String idempotentKey;
}
