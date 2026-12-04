package com.carl.mall.order.flash.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 神抢手活动项（商家报名：真实菜品 + 真实优惠力度）
 */
@Data
@TableName("t_flash_item")
public class FlashItem {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long activityId;
    private Long shopId;
    private Long dishId;
    private String dishName;
    private BigDecimal originPrice;
    private BigDecimal flashPrice;
    private Integer perLimit;
    /** 0待审/1已上架/2下架 */
    private Integer status;
    private Long auditBy;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
