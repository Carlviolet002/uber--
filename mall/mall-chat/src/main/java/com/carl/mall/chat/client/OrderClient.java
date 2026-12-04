package com.carl.mall.chat.client;

import com.carl.mall.chat.client.dto.OrderParticipants;
import com.carl.mall.common.discovery.ServiceEndpointResolver;
import com.carl.mall.common.exception.BizException;
import com.carl.mall.common.resilience.ResilienceTemplate;
import com.carl.mall.common.result.Result;
import com.carl.mall.common.result.ResultCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 订单服务客户端（RestClient 直连，不经网关），复用 OP-1 解析 + OP-2 韧性。
 * 仅一个接口：拉取订单参与者用于聊天权限校验。
 */
@Slf4j
@Component
public class OrderClient {

    private final SimpleClientHttpRequestFactory factory;
    private final String orderUrl;
    private final ServiceEndpointResolver resolver;
    private final ResilienceTemplate resilience;

    public OrderClient(@Value("${mall.services.order-url:http://localhost:8083}") String orderUrl,
                       ServiceEndpointResolver resolver,
                       ResilienceTemplate resilience) {
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(1000);
        f.setReadTimeout(2000);
        this.factory = f;
        this.orderUrl = orderUrl;
        this.resolver = resolver;
        this.resilience = resilience;
    }

    private RestClient rc() {
        return RestClient.builder()
                .baseUrl(resolver.resolve("mall-order", orderUrl))
                .requestFactory(factory)
                .build();
    }

    /** 查询订单参与者：userId / shopId / riderId / status（用于聊天权限校验）。 */
    public OrderParticipants participants(String orderNo) {
        return resilience.run("chatOrder.participants", () -> {
            Result<OrderParticipants> result = rc().get()
                    .uri("/internal/order/{orderNo}/participants", orderNo)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Result<OrderParticipants>>() {
                    });
            if (result == null || result.getCode() != ResultCode.SUCCESS) {
                throw new BizException("订单查询失败");
            }
            return result.getData();
        }, () -> {
            throw new BizException("订单服务不可用");
        });
    }

    /** 按订单主键查参与者（聊天室标题用 orderNo/shopId）。失败返回 null，标题降级。 */
    public OrderParticipants participantsById(Long orderId) {
        try {
            Result<OrderParticipants> result = rc().get()
                    .uri("/internal/order/id/{orderId}/participants", orderId)
                    .retrieve()
                    .body(new ParameterizedTypeReference<Result<OrderParticipants>>() {
                    });
            return result == null || result.getCode() != ResultCode.SUCCESS ? null : result.getData();
        } catch (Exception e) {
            return null;
        }
    }
}
