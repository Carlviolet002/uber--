package com.carl.mall.order.flash.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 神抢手活动（管理端控制生命周期）
 */
@Data
@TableName("t_flash_activity")
public class FlashActivity {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private String title;
    private String cover;
    /** 0草稿/1已发布/2进行中/3已结束/4已结算 */
    private Integer status;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private Long publishedBy;
    private Long openBy;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
    private Integer deleted;
}
