package com.carl.mall.chat.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 内部入群请求：订单服务在骑手接单后调用，把骑手加入订单群。
 */
@Data
public class JoinGroupDTO {

    @NotBlank
    private String orderNo;

    /** USER | SHOP | RIDER */
    @NotBlank
    private String role;

    /** 聊天身份ID：RIDER=riderId */
    @NotNull
    private Long identityId;
}
