package com.carl.mall.order.flash.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 神抢手抢购去重流水（跨重启幂等；status: 0受理/1成功/2失败）
 */
@Data
@TableName("t_flash_grab_log")
public class FlashGrabLog {

    @TableId(value = "id", type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String idempotentKey;
    private Long itemId;
    private Integer num;
    private String orderNo;
    private Integer status;
    private LocalDateTime createTime;
}
