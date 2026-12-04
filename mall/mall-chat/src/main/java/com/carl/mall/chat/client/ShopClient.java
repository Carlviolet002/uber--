package com.carl.mall.chat.client;

import com.carl.mall.chat.client.dto.ShopBrief;
import com.carl.mall.common.discovery.ServiceEndpointResolver;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * 店铺服务客户端（RestClient 直连，不经网关）：查店铺名用于聊天室标题。
 * 失败返回 null，由调用方回退显示订单号，不影响聊天功能。
 */
@Component
public class ShopClient {

    private final ServiceEndpointResolver resolver;
    private final String shopUrl;
    private final SimpleClientHttpRequestFactory factory;

    public ShopClient(ServiceEndpointResolver resolver,
                      @Value("${mall.services.shop-url:http://localhost:8082}") String shopUrl) {
        this.resolver = resolver;
        this.shopUrl = shopUrl;
        SimpleClientHttpRequestFactory f = new SimpleClientHttpRequestFactory();
        f.setConnectTimeout(1000);
        f.setReadTimeout(2000);
        this.factory = f;
    }

    /** 查店铺名：直连服务用 /shop/{id}，不带网关 /api 前缀。 */
    public String shopName(Long shopId) {
        if (shopId == null) {
            return null;
        }
        try {
            RestClient rc = RestClient.builder()
                    .baseUrl(resolver.resolve("mall-shop", shopUrl))
                    .requestFactory(factory)
                    .build();
            var result = rc.get()
                    .uri("/shop/{id}", shopId)
                    .retrieve()
                    .body(new ParameterizedTypeReference<com.carl.mall.common.result.Result<ShopBrief>>() {
                    });
            if (result == null || result.getCode() != 200 || result.getData() == null) {
                return null;
            }
            return result.getData().getName();
        } catch (Exception e) {
            return null;
        }
    }
}
