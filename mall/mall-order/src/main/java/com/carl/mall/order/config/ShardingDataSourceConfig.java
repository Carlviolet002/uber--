package com.carl.mall.order.config;

import com.zaxxer.hikari.HikariDataSource;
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

/** 3306 普通交易，3307/3308 秒杀交易。物理表使用独立名称，保留旧表。 */
@Configuration
@ConditionalOnProperty(name = "mall.sharding.enabled", havingValue = "true")
public class ShardingDataSourceConfig {

    static {
        // Java 21 移除了 JDK 内置 JAXB，ShardingSphere 5.4.1 的 standalone 仓库初始化
        // 默认找 JDK8 专属的 com.sun.xml.internal.bind.v2.ContextFactory（不存在）。
        // 显式指定 jaxb-impl 2.3.0 提供的实现类，避免启动报 JAXBException。
        System.setProperty("javax.xml.bind.context.factory", "com.sun.xml.bind.v2.ContextFactory");
    }

    /** 自定义精准路由算法（基因法）在规则中的注册名 */
    private static final String ALG_GENE = "order-gene";

    private final Environment env;
    private final Map<String, HikariDataSource> pools = new java.util.concurrent.ConcurrentHashMap<>();

    public Map<String, Map<String, Integer>> poolSnapshot() {
        Map<String, Map<String, Integer>> result = new java.util.LinkedHashMap<>();
        pools.forEach((name, pool) -> {
            var stats = pool.getHikariPoolMXBean();
            if (stats != null) result.put(name, Map.of("active", stats.getActiveConnections(),
                    "idle", stats.getIdleConnections(), "waiting", stats.getThreadsAwaitingConnection(),
                    "max", pool.getMaximumPoolSize()));
        });
        return result;
    }

    public ShardingDataSourceConfig(Environment env) {
        this.env = env;
    }

    @Bean
    @Primary
    public DataSource shardingDataSource() throws SQLException {
        boolean lab = env.matchesProfiles("trade-lab");
        if (env.matchesProfiles("single")) throw new IllegalStateException("single 模式禁止开启分片数据源");
        if (lab && !env.containsProperty("MALL_SHARD_LAB_URL")) {
            throw new IllegalStateException("单库多表实验必须指定独立 MALL_SHARD_LAB_URL");
        }
        Map<String, DataSource> dataSources = lab ? Map.of("biz", buildDataSource("biz","MALL_SHARD_LAB",3306)) : Map.of(
                "ds0", buildDataSource("ds0", "MALL_SHARD_DS0", 3307),
                "ds1", buildDataSource("ds1", "MALL_SHARD_DS1", 3308),
                "biz", buildDataSource("biz", "MALL_SHARD_BIZ", 3306));

        ShardingRuleConfiguration sharding = new ShardingRuleConfiguration();

        for (String name : List.of("t_order", "t_order_detail", "t_order_status_log",
                "t_payment_mock", "t_outbox", "t_flash_grab_log")) {
            boolean grab = name.equals("t_flash_grab_log");
            String nodes = (grab ? "" : "biz.biz_" + name + ",") + (lab
                    ? "biz.lab_" + name + "_${0..3}"
                    : "ds${0..1}.flash_" + name + "_${0..1}");
            String keys = switch (name) {
                case "t_flash_grab_log" -> "user_id";
                case "t_order" -> "route_slot,order_no,user_id";
                case "t_payment_mock" -> "route_slot,order_no";
                default -> "route_slot";
            };
            var table = new ShardingTableRuleConfiguration(name, nodes);
            if (!lab) table.setDatabaseShardingStrategy(new ComplexShardingStrategyConfiguration(keys, ALG_GENE));
            table.setTableShardingStrategy(new ComplexShardingStrategyConfiguration(keys, ALG_GENE));
            sharding.getTables().add(table);
        }
        Properties geneProps = new Properties();
        geneProps.setProperty("strategy", "COMPLEX");
        geneProps.setProperty("algorithmClassName", "com.carl.mall.order.sharding.TradeAlgorithm");
        sharding.getShardingAlgorithms().put(ALG_GENE, new AlgorithmConfiguration("CLASS_BASED", geneProps));

        SingleRuleConfiguration single = new SingleRuleConfiguration(List.of("biz.t_review", "biz.t_flash_activity", "biz.t_flash_item", "biz.t_flash_stock"), "biz");
        List<RuleConfiguration> rules = List.of(sharding, single);

        Properties props = new Properties();
        props.setProperty("sql-show", env.getProperty("mall.sharding.sql-show", "true"));

        return ShardingSphereDataSourceFactory.createDataSource(dataSources, rules, props);
    }

    /**
     * 构建分片数据源。连接信息支持环境变量覆盖，格式与旧 YAML 一致：
     * MALL_SHARD_DS0_URL / _USER / _PASS（ds1 同理）。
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
        int poolSize = env.getProperty("mall.sharding.pool-size", Integer.class, 10);
        ds.setMaximumPoolSize(poolSize);
        ds.setMinimumIdle(1);
        ds.setConnectionTimeout(env.getProperty("MALL_DB_CONN_TIMEOUT",Long.class,8000L));
        pools.put(name,ds);
        return ds;
    }
}
