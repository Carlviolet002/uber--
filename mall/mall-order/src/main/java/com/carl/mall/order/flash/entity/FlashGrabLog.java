package com.carl.mall.order.flash.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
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

    /** 雪花 ID（分片表 t_flash_grab_log_0/1 下自增会跨片重复） */
    @TableId(value = "id", type = IdType.ASSIGN_ID)
    private Long id;
    /** 分片键。🔴 UPDATE 时排除，否则 grabLogMapper.updateById 会被 ShardingSphere 拒绝 */
    @TableField(updateStrategy = FieldStrategy.NEVER)
    private Long userId;
    private String idempotentKey;
    private Long itemId;
    private Integer num;
    private String orderNo;
    private Integer status;
    private LocalDateTime createTime;
}
