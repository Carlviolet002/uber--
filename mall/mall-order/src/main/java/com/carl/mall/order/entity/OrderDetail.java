package com.carl.mall.order.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单明细（菜品快照）
 */
@Data
@TableName("t_order_detail")
public class OrderDetail {
    @com.baomidou.mybatisplus.annotation.TableField(updateStrategy = com.baomidou.mybatisplus.annotation.FieldStrategy.NEVER)
    private Integer routeSlot;


    /**
     * 雪花 ID（同 Order：分片下自增会跨片重复，统一 ASSIGN_ID）。
     * 该实体经 OrderDetailVO.items 直接下发前端，故序列化为字符串避免 JS 精度丢失。
     */
    @JsonSerialize(using = ToStringSerializer.class)
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /** 所属订单 ID（雪花，随 items 下发前端，同样转字符串） */
    @JsonSerialize(using = ToStringSerializer.class)
    private Long orderId;

    /**
     * 冗余分片键：与所属订单的 user_id 一致，用于 t_order_detail 按 user_id 分片（绑定表同片）。
     * 🔴 UPDATE 时排除：更新分片键会被 ShardingSphere 拒绝（Can not update sharding value）。
     */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private Long userId;

    private Long dishId;

    /** 菜品名称（下单时快照） */
    private String dishName;

    private Integer num;

    /** 下单时单价（快照） */
    private BigDecimal unitPrice;

    private LocalDateTime createTime;
}
