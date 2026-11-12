package com.carl.mall.order.flash.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.carl.mall.order.flash.entity.FlashStock;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface FlashStockMapper extends BaseMapper<FlashStock> {

    /** DB 条件扣减：affected=0 表示配额已空，需回补 Redis 并撤销资格 */
    @Update("UPDATE t_flash_stock SET stock = stock - 1, version = version + 1, "
            + "update_time = NOW() WHERE item_id = #{itemId} AND stock > 0")
    int decr(@Param("itemId") Long itemId);

    /** 超时关单 / 对账回补 DB 库存（幂等由 Redis 侧条件 Lua 保证） */
    @Update("UPDATE t_flash_stock SET stock = stock + 1, version = version + 1, "
            + "update_time = NOW() WHERE item_id = #{itemId}")
    int incr(@Param("itemId") Long itemId);
}
