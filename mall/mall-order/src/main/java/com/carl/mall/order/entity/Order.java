package com.carl.mall.order.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 订单主表
 */
@Data
@TableName("t_order")
public class Order {
    @com.baomidou.mybatisplus.annotation.TableField(updateStrategy = com.baomidou.mybatisplus.annotation.FieldStrategy.NEVER)
    private Integer routeSlot;


    /**
     * 主键：雪花 ID（ASSIGN_ID，19 位）。
     * 分片场景下自增 ID 会在多张物理表间重复，导致 updateById / selectById 全路由时串改数据，
     * 故统一改用 MyBatis-Plus 内置雪花（全局唯一，无需额外依赖）。
     * 注意：19 位超出 JS Number 安全整数范围，对外 VO 需用 ToStringSerializer 输出字符串。
     */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * 订单号（21 位：yyyyMMddHHmmss + 0 + 5 位序列 + 1 位路由；分片模式下末位 = route_slot）。
     *
     * <p>🔴 updateStrategy = NEVER：order_no 是分片键之一，updateById 会把所有字段都写进 SET，
     * ShardingSphere 检测到"更新分片键"会直接抛
     * {@code Can not update sharding value for table 't_order'}。
     * 订单号本身也不该被修改，故在 UPDATE 中永久排除（INSERT 不受影响）。
     */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private String orderNo;

    /** 幂等令牌（客户端传入的 idempotentKey），唯一约束兜底防止重复下单 */
    private String uniqToken;

    /**
     * 下单用户 ID —— 分片键。
     *
     * <p>🔴 updateStrategy = NEVER：理由同 orderNo，updateById 带上分片键会直接报错。
     * 用户的订单归属不会变更，排除出 UPDATE 是安全的。
     */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private Long userId;

    private Long shopId;

    /** 送达地址经度（快照） */
    private Double addressLng;

    /** 送达地址纬度（快照） */
    private Double addressLat;

    /** 订单状态：1 待支付 2 待接单 3 派单中 4 待取餐 5 配送中 6 已完成 7 已取消 8 已退款 9 备餐中 11 已送达待确认 */
    private Integer status;

    /** 订单总额（商品 + 配送费） */
    private BigDecimal total;

    /** 实付金额 */
    private BigDecimal payAmount;

    private BigDecimal deliveryFee;

    /** 配送方式：DELIVERY 外卖配送（需骑手派送）/ PICKUP 到店自提（不进入派单池、免配送费） */
    private String deliveryType;

    private LocalDateTime createdAt;

    private LocalDateTime payAt;

    private LocalDateTime acceptAt;

    private LocalDateTime assignAt;

    private LocalDateTime pickupAt;

    private LocalDateTime deliverAt;

    private LocalDateTime cancelAt;

    /** 出餐完成时间（商家出餐时记录） */
    private LocalDateTime cookTime;

    /** 送达时间（骑手送达，待用户确认收货） */
    private LocalDateTime deliveredTime;

    /** 用户确认收货时间 */
    private LocalDateTime confirmTime;

    /** 催单次数 */
    private Integer urgeCount;

    /** 最近一次催单时间 */
    private LocalDateTime urgeLastTime;

    /** 订单备注 */
    private String remark;

    /** 餐具份数 */
    private Integer tableware;

    /** 期望送达 / 期望自提时间（按 delivery_type 区分语义） */
    private String expectTime;

    /** 是否已评价：0 未评价 / 1 已评价 */
    private Integer reviewed;

    /** 接单骑手 */
    private Long riderId;

    /** 神抢手活动项 ID（非秒杀单为 null） */
    private Long activityItemId;

    /** 神抢手秒杀快照价（非秒杀单为 null） */
    private BigDecimal flashPrice;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}
