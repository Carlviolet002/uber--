package com.carl.mall.order.client;

import com.carl.mall.common.discovery.ServiceEndpointResolver;
import com.carl.mall.common.result.Result;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 聊天服务客户端（RestClient 直连，不经网关）：骑手接单后把骑手加入订单群。
 * 失败不影响下单/派单主链路，仅告警。
 */
@Slf4j
@Component
public class ChatClient {

    private final ServiceEndpointResolver resolver;
    private final String chatUrl;
    private final SimpleClientHttpRequestFactory factory;

    public ChatClient(ServiceEndpointResolver resolver,
                      @Value("${mall.services.chat-url:http://localhost:8085}") String chatUrl) {
        this.resolver = resolver;
        this.chatUrl = chatUrl;
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(1000);
        f.setReadTimeout(2000);
        this.factory = f;
    }

    /** 骑手接单后入群：role=RIDER，identityId=riderId（聊天中骑手身份即 riderId）。 */
    public void joinRiderGroup(String orderNo, Long riderId) {
        try {
            RestClient rc = RestClient.builder()
                    .baseUrl(resolver.resolve("mall-chat", chatUrl))
                    .requestFactory(factory)
                    .build();
            Result<?> result = rc.post()
                    .uri("/internal/chat/group/join")
                    .body(java.util.Map.of("orderNo", orderNo, "role", "RIDER", "identityId", riderId))
                    .retrieve()
                    .body(new ParameterizedTypeReference<Result<?>>() {
                    });
            if (result == null || result.getCode() != 200) {
                log.warn("[骑手入群] 订单 {} 入群失败: {}", orderNo, result == null ? "无响应" : result.getMsg());
            } else {
                log.info("[骑手入群] 订单 {} 骑手 {} 已加入订单群", orderNo, riderId);
            }
        } catch (Exception e) {
            log.warn("[骑手入群] 订单 {} 调用 chat 失败（不影响派单）: {}", orderNo, e.getMessage());
        }
    }
}
