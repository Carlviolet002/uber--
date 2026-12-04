package com.carl.mall.chat.client.dto;

import lombok.Data;

/** 店铺简要信息（聊天室标题只需要店铺名） */
@Data
public class ShopBrief {
    private Long id;
    private String name;
}
