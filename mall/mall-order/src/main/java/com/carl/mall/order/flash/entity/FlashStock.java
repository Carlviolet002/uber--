package com.carl.mall.order.flash.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 秒杀库存账务：MySQL 侧唯一库存真源，按报名项 itemId 维度。
 */
@Data
@TableName("t_flash_stock")
public class FlashStock {

    @TableId(value = "item_id", type = IdType.INPUT)
    private Long itemId;

    private Integer stock;

    private Integer version;

    private LocalDateTime updateTime;
}
