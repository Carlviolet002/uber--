package com.carl.mall.chat;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.discovery.EnableDiscoveryClient;

/**
 * 聊天服务（端口 8085）。
 * <p>提供 STOMP over WebSocket 实时消息 + REST 历史/会话/未读接口；会话绑定订单，
 * 权限经订单服务 participants 接口校验（用户=userId / 商家=shopId / 骑手=riderId）。</p>
 */
@SpringBootApplication(scanBasePackages = "com.carl.mall")
@EnableDiscoveryClient
@MapperScan("com.carl.mall.chat.mapper")
public class ChatApplication {

    public static void main(String[] args) {
        SpringApplication.run(ChatApplication.class, args);
    }
}
