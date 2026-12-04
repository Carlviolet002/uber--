package com.carl.mall.chat.config;

import org.apache.shardingsphere.driver.api.yaml.YamlShardingSphereDataSourceFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.util.StreamUtils;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 分库分表数据源配置（mall-chat，ShardingSphere 5.4.1）。
 *
 * <p>仅当 {@code mall.sharding.enabled=true} 时生效；mock / 未开启的 real 走原单数据源，零改动。
 * 分片规则：t_chat_message 按 session_id % 2 分 2 库 2 表；
 * t_chat_session / t_chat_session_member 作为广播表（两实例各存一份，避免跨片 JOIN）。
 */
@Configuration
@ConditionalOnProperty(name = "mall.sharding.enabled", havingValue = "true")
public class ShardingDataSourceConfig {

    static {
        // Java 21 无内置 JAXB，显式指定 jaxb-impl 2.3.0 的 ContextFactory（见 order 模块同款说明）
        System.setProperty("javax.xml.bind.context.factory", "com.sun.xml.bind.v2.ContextFactory");
    }

    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}:]+)(?::([^}]*))?}");

    private final Environment env;

    @Value("${mall.sharding.config:sharding-chat.yaml}")
    private String configLocation;

    public ShardingDataSourceConfig(Environment env) {
        this.env = env;
    }

    @Bean
    @Primary
    public DataSource shardingDataSource() throws IOException, java.sql.SQLException {
        ClassPathResource resource = new ClassPathResource(configLocation);
        String yaml = StreamUtils.copyToString(resource.getInputStream(), StandardCharsets.UTF_8);
        yaml = resolvePlaceholders(yaml);
        return YamlShardingSphereDataSourceFactory.createDataSource(yaml.getBytes(StandardCharsets.UTF_8));
    }

    private String resolvePlaceholders(String text) {
        Matcher matcher = PLACEHOLDER.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (matcher.find()) {
            String key = matcher.group(1);
            String defaultValue = matcher.group(2);
            String value = env.getProperty(key, defaultValue == null ? "" : defaultValue);
            matcher.appendReplacement(sb, Matcher.quoteReplacement(value));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }
}
