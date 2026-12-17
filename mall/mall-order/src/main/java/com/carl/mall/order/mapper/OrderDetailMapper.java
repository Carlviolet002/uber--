package com.carl.mall.order.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.carl.mall.order.entity.OrderDetail;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 订单明细 Mapper
 */
public interface OrderDetailMapper extends BaseMapper<OrderDetail> {

    /**
     * 批量插入订单明细，替换逐条 insert 的 N+1 写法。
     *
     * <p>🔴 必须显式带 id 列：这是手写 SQL，不走 MyBatis-Plus 的 insert，因此
     * {@code @TableId(type = ASSIGN_ID)} 不会自动填充雪花 ID。而分片表的 id 已去掉
     * AUTO_INCREMENT（BIGINT NOT NULL），漏掉 id 会直接报
     * {@code Field 'id' doesn't have a default value}。
     * 调用方（OrderService.persistOrder）负责给每个明细 setId(IdWorker.getId())。
     */
    @Insert("<script>INSERT INTO t_order_detail (id, order_id, route_slot, user_id, dish_id, dish_name, num, unit_price, create_time) " +
            "VALUES " +
            "<foreach collection='list' item='d' separator=','>" +
            "(#{d.id}, #{d.orderId}, #{d.routeSlot}, #{d.userId}, #{d.dishId}, #{d.dishName}, #{d.num}, #{d.unitPrice}, #{d.createTime})" +
            "</foreach></script>")
    void insertBatch(@Param("list") List<OrderDetail> list);
}
