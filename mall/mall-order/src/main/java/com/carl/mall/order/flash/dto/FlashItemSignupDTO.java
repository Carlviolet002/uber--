package com.carl.mall.order.flash.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.math.BigDecimal;

/**
 * 商家报名 / 编辑活动项入参
 */
@Data
public class FlashItemSignupDTO {
    /** 编辑时传 */
    private Long id;
    @NotNull(message = "店铺ID必填")
    private Long shopId;
    @NotNull(message = "活动ID必填")
    private Long activityId;
    @NotNull(message = "菜品ID必填")
    private Long dishId;
    @NotNull(message = "秒杀价必填")
    private BigDecimal flashPrice;
    @NotNull(message = "库存必填")
    @Min(1)
    private Integer total;
    @Min(1)
    private Integer perLimit = 1;
}
