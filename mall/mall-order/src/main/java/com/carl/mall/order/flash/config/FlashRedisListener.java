package com.carl.mall.order.flash.config;

import com.carl.mall.order.flash.ws.FlashWsHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.PatternTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * real 模式：订阅 Redis pub/sub flash:pub:*，将消息分发到本地 WS 会话
 * （解决"用户连在实例 A，抢单落在实例 B"的跨实例推送）
 */
@Slf4j
@Configuration
@ConditionalOnProperty(name = "mall.mock.enabled", havingValue = "false")
public class FlashRedisListener {

    @Bean
    public RedisMessageListenerContainer flashRedisListenerContainer(StringRedisTemplate redis,
                                                           FlashWsHandler handler,
                                                           ObjectMapper mapper) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(redis.getConnectionFactory());
        container.addMessageListener((message, pattern) -> {
            try {
                String channel = new String(message.getChannel(), StandardCharsets.UTF_8);
                String body = new String(message.getBody(), StandardCharsets.UTF_8);
                if (channel.startsWith("flash:pub:result:")) {
                    Long userId = Long.parseLong(channel.substring("flash:pub:result:".length()));
                    handler.pushToUser(userId, mapper.readValue(body, Map.class));
                } else if (channel.startsWith("flash:pub:stock:")) {
                    Long itemId = Long.parseLong(channel.substring("flash:pub:stock:".length()));
                    handler.pushToItem(itemId, mapper.readValue(body, Map.class));
                }
            } catch (Exception e) {
                log.warn("[flash-ws] 订阅分发失败: {}", e.getMessage());
            }
        }, new PatternTopic("flash:pub:*"));
        return container;
    }
}
