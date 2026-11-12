package com.carl.mall.order.flash.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.carl.mall.order.flash.entity.FlashActivity;
import org.apache.ibatis.annotations.Mapper;

/** 平台活动（@MapperScan 已纳入 flash.mapper 包） */
@Mapper
public interface FlashActivityMapper extends BaseMapper<FlashActivity> {
}
