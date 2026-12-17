package com.carl.mall.order.flash.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.carl.mall.order.flash.entity.FlashGrabLog;
import org.apache.ibatis.annotations.Mapper;

@Mapper
public interface FlashGrabLogMapper extends BaseMapper<FlashGrabLog> {
    @org.apache.ibatis.annotations.Select("SELECT SUM(num) FROM t_flash_grab_log WHERE item_id=#{item} AND user_id=#{user} AND status IN (0,1)")
    Long userQuantity(@org.apache.ibatis.annotations.Param("item") long item,
                      @org.apache.ibatis.annotations.Param("user") long user);

    @org.apache.ibatis.annotations.Select("SELECT SUM(num) FROM t_flash_grab_log WHERE item_id=#{itemId} AND status IN (0,1)")
    Long reserved(@org.apache.ibatis.annotations.Param("itemId") Long itemId);

    @org.apache.ibatis.annotations.Select("SELECT SUM(num) FROM t_flash_grab_log WHERE item_id=#{itemId} AND status=#{status}")
    Long quantity(@org.apache.ibatis.annotations.Param("itemId") Long itemId,
                  @org.apache.ibatis.annotations.Param("status") int status);
}
