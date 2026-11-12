package com.carl.mall.order.flash.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 平台活动（场次）：由 admin 创建并开启。
 * status 是可见性硬门槛：0 未开启 / 1 已开启 / 2 已结束。
 * 商品信息已下沉到 t_flash_item，此表只承载活动级元信息。
 */
@Data
@TableName("t_flash_activity")
public class FlashActivity {

    @TableId(value = "id", type = IdType.INPUT)
    private Long id;

    private String title;

    /** 场次号（预留），活动 id 已能区分场次 */
    private Integer round;

    /** 单商品限购 */
    private Integer limitPerUser;

    private LocalDateTime startAt;

    private LocalDateTime endAt;

    private Integer status;

    private Integer enabled;

    @TableLogic
    private Integer deleted;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;
}
