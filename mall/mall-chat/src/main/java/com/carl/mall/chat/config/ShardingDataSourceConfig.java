package com.carl.mall.chat.config;

import com.zaxxer.hikari.HikariDataSource;
import org.apache.shardingsphere.broadcast.config.BroadcastRuleConfiguration;
import org.apache.shardingsphere.driver.api.ShardingSphereDataSourceFactory;
import org.apache.shardingsphere.infra.algorithm.core.config.AlgorithmConfiguration;
import org.apache.shardingsphere.infra.config.rule.RuleConfiguration;
import org.apache.shardingsphere.sharding.api.config.ShardingRuleConfiguration;
import org.apache.shardingsphere.sharding.api.config.rule.ShardingTableRuleConfiguration;
import org.apache.shardingsphere.sharding.api.config.strategy.sharding.ComplexShardingStrategyConfiguration;
import org.apache.shardingsphere.single.config.SingleRuleConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Properties;

/**
 * 分库分表数据源配置（mall-chat，ShardingSphere 5.4.1，<b>编程式构建</b>）。
 *
 * <p>仅当 {@code mall.sharding.enabled=true} 时生效；mock / 未开启的 real 走原单数据源，零改动。
 * 分片规则：t_chat_message 按 session_id % 2 分 2 库 2 表；
 * t_chat_session / t_chat_session_member 作为广播表（两实例各存一份，避免跨片 JOIN）。
 *
 * <p>🔴 为什么不用 {@code YamlShardingSphereDataSourceFactory}：
 * ShardingSphere 5.4.1 依赖 snakeyaml 1.33（用 {@code new Representer()} 无参构造），
 * 而 Spring Boot 3.2.5 的 BOM 把 snakeyaml 升到 2.2（已删除无参构造）→ 运行时
 * {@code NoSuchMethodError}。同时 {@code STANDARD + MOD} 配普通表会抛
 * {@code can not use auto sharding algorithm}。故改为编程式 + CLASS_BASED 自定义算法。
 */
@Configuration
@ConditionalOnProperty(name = "mall.sharding.enabled", havingValue = "true")
public class ShardingDataSourceConfig {

    static {
        // Java 21 移除内置 JAXB，ShardingSphere standalone 仓库初始化需要显式指定实现
        System.setProperty("javax.xml.bind.context.factory", "com.sun.xml.bind.v2.ContextFactory");
    }

    private static final String ALG_SESSION = "chat-session-mod";

    private final Environment env;

    public ShardingDataSourceConfig(Environment env) {
        this.env = env;
    }

    @Bean
    @Primary
    public DataSource shardingDataSource() throws SQLException {
        Map<String, DataSource> dataSources = Map.of(
                "ds0", buildDataSource("ds0", "MALL_CHAT_DS0", 3307),
                "ds1", buildDataSource("ds1", "MALL_CHAT_DS1", 3308));

        ShardingRuleConfiguration sharding = new ShardingRuleConfiguration();

        ShardingTableRuleConfiguration message = new ShardingTableRuleConfiguration(
                "t_chat_message", "ds${0..1}.t_chat_message_${0..1}");
        message.setDatabaseShardingStrategy(
                new ComplexShardingStrategyConfiguration("session_id", ALG_SESSION));
        message.setTableShardingStrategy(
                new ComplexShardingStrategyConfiguration("session_id", ALG_SESSION));
        sharding.getTables().add(message);

        Properties algProps = new Properties();
        algProps.setProperty("strategy", "COMPLEX");
        algProps.setProperty("algorithmClassName",
                "com.carl.mall.chat.sharding.ChatSessionShardingAlgorithm");
        sharding.getShardingAlgorithms().put(ALG_SESSION, new AlgorithmConfiguration("CLASS_BASED", algProps));

        // 广播表：同一行写两个实例（主键必须由应用侧雪花生成，否则两边自增会分裂）
        BroadcastRuleConfiguration broadcast = new BroadcastRuleConfiguration(
                List.of("t_chat_session", "t_chat_session_member"));

        // 单表兜底：其余未配置表统一走 ds0。
        // ⚠️ 必须声明 tables = "*.*"，只设 defaultDataSource 不生效（未声明表会落到无序首数据源）。
        SingleRuleConfiguration single = new SingleRuleConfiguration(List.of("*.*"), "ds0");

        List<RuleConfiguration> rules = List.of(sharding, broadcast, single);

        Properties props = new Properties();
        props.setProperty("sql-show", env.getProperty("mall.sharding.sql-show", "true"));

        return ShardingSphereDataSourceFactory.createDataSource(dataSources, rules, props);
    }

    /**
     * 连接信息支持环境变量覆盖：MALL_CHAT_DS0_URL / _USER / _PASS（ds1 同理）。
     */
    private DataSource buildDataSource(String name, String envPrefix, int defaultPort) {
        HikariDataSource ds = new HikariDataSource();
        ds.setPoolName("shard-" + name);
        ds.setDriverClassName("com.mysql.cj.jdbc.Driver");
        ds.setJdbcUrl(env.getProperty(envPrefix + "_URL",
                "jdbc:mysql://localhost:" + defaultPort + "/mall_db"
                        + "?serverTimezone=Asia/Shanghai&useSSL=false&allowPublicKeyRetrieval=true"));
        ds.setUsername(env.getProperty(envPrefix + "_USER", "mall"));
        ds.setPassword(env.getProperty(envPrefix + "_PASS", "mall@123"));
        ds.setMaximumPoolSize(Integer.parseInt(env.getProperty("mall.sharding.pool-size", "10")));
        ds.setMinimumIdle(1);
        return ds;
    }
}
