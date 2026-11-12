package com.carl.mall.order.flash.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 商家报名商品：一个平台活动下多个商家、每个商家可提交多个商品。
 * 库存真源在 t_flash_stock（按 itemId），价格快照在此表，落单只认 flashPrice。
 */
@Data
@TableName("t_flash_item")
public class FlashItem {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;

    private Long activityId;

    private Long shopId;

    private Long dishId;

    /** 展示名，可填「超值双人套餐」 */
    private String itemName;

    /** 优惠前价（商家提交，后端校验与菜品原价受控） */
    private BigDecimal originPrice;

    /** 优惠后价 */
    private BigDecimal flashPrice;

    /** 预留审核：当前不审核，提交即 1 自动通过 */
    private Integer auditStatus;

    /** 0 草稿 / 1 已生效 / 2 已下架 */
    private Integer status;

    @TableLogic
    private Integer deleted;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
