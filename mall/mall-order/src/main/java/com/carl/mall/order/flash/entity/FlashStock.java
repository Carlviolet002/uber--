package com.carl.mall.order.flash.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 神抢手库存账本（真实可售量，独立库存服务；version 乐观锁）
 */
@Data
@TableName("t_flash_stock")
public class FlashStock {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long itemId;
    private Integer total;
    private Integer available;
    private Integer sold;
    private Long version;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
