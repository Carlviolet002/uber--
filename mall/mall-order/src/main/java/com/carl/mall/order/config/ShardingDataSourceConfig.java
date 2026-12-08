package com.carl.mall.order.config;

import com.zaxxer.hikari.HikariDataSource;
import org.apache.shardingsphere.broadcast.config.BroadcastRuleConfiguration;
import org.apache.shardingsphere.driver.api.ShardingSphereDataSourceFactory;
import org.apache.shardingsphere.infra.algorithm.core.config.AlgorithmConfiguration;
import org.apache.shardingsphere.infra.config.rule.RuleConfiguration;
import org.apache.shardingsphere.sharding.api.config.ShardingRuleConfiguration;
import org.apache.shardingsphere.sharding.api.config.rule.ShardingTableReferenceRuleConfiguration;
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
 * 分库分表数据源（ShardingSphere 5.4.1，<b>编程式构建</b>）。
 *
 * <p>设计要点：
 * <ul>
 *   <li>仅当 {@code mall.sharding.enabled=true} 时生效；mock / 未开分片的 real 完全不受影响。</li>
 *   <li>用 {@link ShardingSphereDataSourceFactory} 直接构建规则，不再走
 *       {@code YamlShardingSphereDataSourceFactory}。原因见下方「为什么不用 YAML」。</li>
 *   <li>未在分片/广播规则中出现的表（t_outbox / t_order_status_log / t_shop / t_dish / t_user ...）
 *       由 {@link SingleRuleConfiguration#setDefaultDataSource} 统一路由到 ds0，
 *       否则 ShardingSphere 会对这些表报「找不到数据源」。</li>
 * </ul>
 *
 * <h3>🔴 为什么不用 YAML（三个坑，都是实测踩出来的）</h3>
 * <ol>
 *   <li><b>SnakeYAML 版本冲突（致命）</b>：ShardingSphere 5.4.1 父 pom 锁 snakeyaml 1.33
 *       （内部用 {@code new Representer()} 无参构造），而 Spring Boot 3.2.5 的 BOM 把它覆盖成 2.2，
 *       2.x 已删除无参构造 → 运行时 {@code NoSuchMethodError: Representer.<init>()}。
 *       即 {@code YamlShardingSphereDataSourceFactory} 在 Spring Boot 3 环境里根本不可用。
 *       降级 snakeyaml 又会打断 Boot3 解析 application.yml，无解。</li>
 *   <li><b>占位符替换会吃掉行表达式</b>：手工替换 {@code ${ENV:default}} 时若正则过宽，
 *       会把 ShardingSphere 的 {@code ds${0..1}.t_order_${0..1}} 也替换掉 → actualDataNodes 变
 *       {@code ds.t_order_}，规则整体失效。</li>
 *   <li><b>MOD 算法不能配普通表</b>：{@code STANDARD + MOD} 配在 {@code tables} 上，
 *       5.4.1 抛 {@code can not use auto sharding algorithm}（MOD 被识别为 auto-table 算法）。</li>
 * </ol>
 *
 * <p>分片规则：t_order / t_order_detail / t_flash_grab_log 按 user_id % 2 分 2 库 2 表；
 * t_order + t_order_detail 为绑定表（同片 JOIN）；t_chat_session 为广播表。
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

    /** 自定义精准路由算法（基因法）在规则中的注册名 */
    private static final String ALG_GENE = "order-gene";

    private final Environment env;

    public ShardingDataSourceConfig(Environment env) {
        this.env = env;
    }

    @Bean
    @Primary
    public DataSource shardingDataSource() throws SQLException {
        Map<String, DataSource> dataSources = Map.of(
                "ds0", buildDataSource("ds0", "MALL_SHARD_DS0", 3306),
                "ds1", buildDataSource("ds1", "MALL_SHARD_DS1", 3307));

        ShardingRuleConfiguration sharding = new ShardingRuleConfiguration();

        // t_order：用户订单主表，复合分片键 user_id + order_no（基因法：末位 = user_id % 2）
        ShardingTableRuleConfiguration order = new ShardingTableRuleConfiguration(
                "t_order", "ds${0..1}.t_order_${0..1}");
        order.setDatabaseShardingStrategy(new ComplexShardingStrategyConfiguration("user_id,order_no", ALG_GENE));
        order.setTableShardingStrategy(new ComplexShardingStrategyConfiguration("user_id,order_no", ALG_GENE));
        sharding.getTables().add(order);

        // t_order_detail：绑定表，必须与 t_order 声明完全相同的分片键与算法。
        // 该表实际没有 order_no 列，只会走 user_id 分支（见 OrderDetail 注释）。
        ShardingTableRuleConfiguration detail = new ShardingTableRuleConfiguration(
                "t_order_detail", "ds${0..1}.t_order_detail_${0..1}");
        detail.setDatabaseShardingStrategy(new ComplexShardingStrategyConfiguration("user_id,order_no", ALG_GENE));
        detail.setTableShardingStrategy(new ComplexShardingStrategyConfiguration("user_id,order_no", ALG_GENE));
        sharding.getTables().add(detail);

        // t_flash_grab_log：只有 user_id 一个分片键，复用同一算法（单列 complex）
        ShardingTableRuleConfiguration grabLog = new ShardingTableRuleConfiguration(
                "t_flash_grab_log", "ds${0..1}.t_flash_grab_log_${0..1}");
        grabLog.setDatabaseShardingStrategy(new ComplexShardingStrategyConfiguration("user_id", ALG_GENE));
        grabLog.setTableShardingStrategy(new ComplexShardingStrategyConfiguration("user_id", ALG_GENE));
        sharding.getTables().add(grabLog);

        // 绑定表：t_order 与 t_order_detail 同片，保证关联查询不跨库
        sharding.getBindingTableGroups().add(
                new ShardingTableReferenceRuleConfiguration("order-detail-binding", "t_order,t_order_detail"));

        // 注册自定义算法（CLASS_BASED + COMPLEX）
        Properties geneProps = new Properties();
        geneProps.setProperty("strategy", "COMPLEX");
        geneProps.setProperty("algorithmClassName", "com.carl.mall.order.sharding.OrderGeneShardingAlgorithm");
        sharding.getShardingAlgorithms().put(ALG_GENE, new AlgorithmConfiguration("CLASS_BASED", geneProps));

        // 广播表：两实例各一份
        BroadcastRuleConfiguration broadcast = new BroadcastRuleConfiguration(List.of("t_chat_session"));

        // 单表兜底：所有未在规则中出现的表（t_outbox / t_order_status_log / t_payment_mock /
        // t_review / t_shop / t_dish / t_user / t_flash_* ...）统一路由到 ds0。
        // ⚠️ 只设 defaultDataSource 不生效：必须声明 tables = "*.*"（通配所有库表），
        //    否则未声明的表会落到无序的第一个数据源（实测落到了 ds1 → t_outbox 表不存在）。
        SingleRuleConfiguration single = new SingleRuleConfiguration(List.of("*.*"), "ds0");

        List<RuleConfiguration> rules = List.of(sharding, broadcast, single);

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
        ds.setMaximumPoolSize(Integer.parseInt(env.getProperty("mall.sharding.pool-size", "10")));
        ds.setMinimumIdle(1);
        return ds;
    }
}
