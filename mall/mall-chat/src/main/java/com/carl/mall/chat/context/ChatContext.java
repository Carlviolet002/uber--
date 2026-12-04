package com.carl.mall.chat.context;

/**
 * 聊天调用方上下文：userId 来自 JWT（网关注入 X-User-Id）；
 * role 为调用方当前角色上下文（USER/SHOP/RIDER，多角色账号需显式指定）；
 * peerId 为商家/骑手自身实体ID（SHOP/RIDER 调用方传入，服务端校验）。
 * identity() 返回该调用方在聊天中的身份ID：用户=userId，商家/骑手=peerId。
 */
public record ChatContext(Long userId, String role, Long peerId) {

    public Long identity() {
        return "USER".equals(role) ? userId : peerId;
    }
}
