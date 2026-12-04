package com.carl.mall.order.flash.dto;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 活动视图对象（对外）
 */
@Data
public class FlashActivityDTO {
    private Long id;
    private String title;
    private String cover;
    private Integer status;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
}
