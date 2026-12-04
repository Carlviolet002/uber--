package com.carl.mall.order.config;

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
 * 分库分表数据源配置（ShardingSphere 5.4.1，工程化接入）。
 *
 * <p>设计要点：
 * <ul>
 *   <li>仅当 {@code mall.sharding.enabled=true} 时生效（real 分片模式）；mock / 未开启的 real 走原来的单数据源，零改动。</li>
 *   <li>读取 {@code sharding-order.yaml}，用 Spring Environment 替换 {@code ${ENV:default}} 占位符
 *       （ShardingSphere 自身不解析 Spring 占位符，故在此手动替换）。</li>
 *   <li>用 {@code @Primary} 覆盖 Spring Boot 自动配置的单数据源。</li>
 * </ul>
 *
 * <p>分片规则：t_order / t_order_detail / t_flash_grab_log 按 user_id % 2 分 2 库 2 表；
 * 绑定表 t_order+t_order_detail 保证同片 JOIN；广播表 t_chat_session。
 */
@Configuration
@ConditionalOnProperty(name = "mall.sharding.enabled", havingValue = "true")
public class ShardingDataSourceConfig {

    static {
        // Java 21 移除了 JDK 内置 JAXB，ShardingSphere 5.4.1 的 standalone 仓库初始化
        // 默认找 JDK8 专属的 com.sun.xml.internal.bind.v2.ContextFactory（不存在）。
        // 显式指定 jaxb-impl 2.3.0 提供的实现类，避免启动报 JAXBException。
        System.setProperty("javax.xml.bind.context.factory", "com.sun.xml.bind.v2.ContextFactory");
    }

    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}:]+)(?::([^}]*))?}");

    private final Environment env;

    @Value("${mall.sharding.config:sharding-order.yaml}")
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

    /** 把 ${KEY:default} 替换为 Environment 中的值，找不到时用 default。 */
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
