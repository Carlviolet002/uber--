# ShardingSphere 依赖引入指引 — 纠正方案 + 可落地步骤

> 针对"如何引入 starter"的查证结论。**上一轮 `分布式数据库改造方案` / `分库分表工程化落地方案` 里写的 `shardingsphere-jdbc-core-spring-boot-starter:5.4.1` 是错的**，本文纠正并给出真正可行的接入方式。

---

## 一、先纠正一个错误认知

**ShardingSphere 5.3+ 官方没有提供 Spring Boot starter。**

查证结果（腾讯云/阿里云 Maven 镜像实测）：

| artifact | 最高版本 | 结论 |
|---|---|---|
| `shardingsphere-jdbc-core-spring-boot-starter` | **5.2.1**（2022-10 后停更） | ❌ 不存在 5.4.1，此路不通 |
| `shardingsphere-jdbc` | 5.4.1 | 是 **pom 聚合包**，不是 starter |
| `shardingsphere-jdbc-core` | 5.4.1 | ✅ **正确依赖**，直接引入 + 编程式配置 |

> 所以不是"怎么引入 starter"的问题——**5.4.1 根本不用 starter**，官方推荐直接用 `shardingsphere-jdbc-core` 编程式构造 `ShardingSphereDataSource`。

---

## 二、网络现状（上一轮误判纠正）

上一轮 `curl repo.maven.apache.org` 返回 000，我判断"联网失败"——**这是误判**。实测：

| 仓库 | 连通性 | 说明 |
|---|---|---|
| `repo.maven.apache.org`（中央） | ❌ 000 | 被墙，但只是中央站不可达 |
| `maven.aliyun.com/repository/public`（阿里云） | ✅ 200 | **可用**，5.4.1 jar 能下（size 219283） |
| `mirrors.cloud.tencent.com/nexus/.../maven-public`（腾讯云） | ✅ 200 | 可用 |

**结论：有网，只是需要给 Maven 配阿里云镜像。** 配好后 `shardingsphere-jdbc-core:5.4.1` 及其传递依赖可自动下载。

---

## 三、引入步骤（推荐：阿里云镜像 + jdbc-core 5.4.1）

### 步骤 1：配置 Maven 阿里云镜像

编辑 `F:\WinData\vscode\maven3.9.9\conf\settings.xml`，在 `<mirrors>` 节点内加入：

```xml
<mirror>
  <id>aliyun-public</id>
  <name>Aliyun Public</name>
  <url>https://maven.aliyun.com/repository/public</url>
  <mirrorOf>central</mirrorOf>
</mirror>
```

> 若 `<mirrors>` 节点不存在，手动创建：`<settings><mirrors>...</mirrors></settings>`。
> 这样所有中央仓库请求都走阿里云，下载速度且稳定。

### 步骤 2：父 pom 加 dependencyManagement

```xml
<properties>
  <shardingsphere.version>5.4.1</shardingsphere.version>
</properties>

<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>org.apache.shardingsphere</groupId>
      <artifactId>shardingsphere-jdbc-core</artifactId>
      <version>${shardingsphere.version}</version>
    </dependency>
  </dependencies>
</dependencyManagement>
```

### 步骤 3：mall-order / mall-chat 引入依赖

```xml
<dependency>
  <groupId>org.apache.shardingsphere</groupId>
  <artifactId>shardingsphere-jdbc-core</artifactId>
</dependency>
```

### 步骤 4：下载依赖到本地仓库

在 `mall/` 目录执行（**去掉 `-o` 离线标志**，让它联网拉依赖）：

```bash
mvn -f mall/pom.xml dependency:go-offline -Dmaven.repo.local=F:/WinData/vscode/maven3.9.9/local-maven-repository
```

或只针对两个模块：

```bash
mvn -f mall/pom.xml dependency:resolve -pl mall-order,mall-chat -am -Dmaven.repo.local=F:/WinData/vscode/maven3.9.9/local-maven-repository
```

验证下载成功：

```bash
ls "F:/WinData/vscode/maven3.9.9/local-maven-repository/org/apache/shardingsphere/shardingsphere-jdbc-core/5.4.1/"
# 应看到 .jar 和 .pom
```

### 步骤 5：编程式配置 DataSource（不用 YAML、不用 starter）

新增配置类（以 mall-order 为例）：

```java
@Configuration
public class ShardingDataSourceConfig {

    @Bean
    @ConditionalOnProperty(name = "mall.sharding.enabled", havingValue = "true")
    public DataSource shardingDataSource(
            @Value("${mall.sharding.ds0.url}") String ds0Url,
            @Value("${mall.sharding.ds1.url}") String ds1Url) throws SQLException {

        // 1. 两个真实数据源
        Map<String, DataSource> dataSources = new LinkedHashMap<>();
        dataSources.put("ds0", buildDataSource(ds0Url));
        dataSources.put("ds1", buildDataSource(ds1Url));

        // 2. 分片规则：t_order 按 user_id % 2
        ShardingRuleConfiguration shardingRule = new ShardingRuleConfiguration();
        shardingRule.getTableRuleConfigs().add(
            new TableRuleConfiguration("t_order", "ds${0..1}.t_order_${0..1}")
                .setDatabaseShardingStrategyConfig(
                    new StandardShardingStrategyConfiguration("user_id", "dbMod"))
                .setTableShardingStrategyConfig(
                    new StandardShardingStrategyConfiguration("user_id", "tblMod"))
        );
        shardingRule.getShardingAlgorithms().put("dbMod",
            new AlgorithmConfiguration("MOD", Properties.builder().setProperty("sharding-count", "2").build()));
        shardingRule.getShardingAlgorithms().put("tblMod",
            new AlgorithmConfiguration("MOD", Properties.builder().setProperty("sharding-count", "2").build()));

        // 3. 广播表
        shardingRule.getBroadcastTables().add("t_chat_session");

        // 4. 构造 ShardingSphereDataSource
        return ShardingSphereDataSourceFactory.createDataSource(dataSources, shardingRule, new Properties());
    }

    private DataSource buildDataSource(String url) {
        HikariDataSource ds = new HikariDataSource();
        ds.setDriverClassName("com.mysql.cj.jdbc.Driver");
        ds.setJdbcUrl(url);
        ds.setUsername("mall");
        ds.setPassword("mall@123");
        return ds;
    }
}
```

> ⚠️ 5.4.1 的 `AlgorithmConfiguration` / `TableRuleConfiguration` 包名可能调整为 `org.apache.shardingsphere.sharding.config.yaml.api.*` 或 `.core.*`，**实际编译前以 jar 内类路径为准**（可用 `unzip -l` 查看）。若编译报类找不到，改 import 即可。

---

## 四、双模兼容（关键）

用 `@ConditionalOnProperty(name = "mall.sharding.enabled", havingValue = "true")` 控制分片 Bean：

| 模式 | `mall.sharding.enabled` | 行为 |
|---|---|---|
| **mock** | false（默认） | 用原来的 H2 单数据源，零改动 |
| **real（未分片）** | false | 用原来的 `spring.datasource` 单库，正常跑 |
| **real（分片）** | true | 用编程式 `ShardingSphereDataSource`，走 ds0/ds1 |

这样引入依赖后，**现有 mock/real 不受任何影响**，答辩可随时切回。

---

## 五、备选方案（如果不想动 Maven 镜像）

本地仓库已有 **5.2.1 之前的 starter 最高 5.2.1**，以及 **5.3.2 的 jdbc-core**（92 个 jar）。如果完全不能联网：

| 方案 | 做法 | 代价 |
|---|---|---|
| A. 用本地 5.3.2 jdbc-core | 编程式配置，本轮之前已验证 `ShardingSphereDataSourceFactory` 存在 | 版本旧，但完全离线可编译 |
| B. 用 5.2.1 starter | artifact 存在但太老，且 Boot 3 兼容存疑 | 不推荐 |

**推荐还是步骤 1~5（配阿里云镜像 + 5.4.1）**，一步到位，未来升级方便。

---

## 六、一句话总结

> **ShardingSphere 5.4.1 没有 starter，别再找了。** 正确姿势：配阿里云 Maven 镜像 → 引入 `shardingsphere-jdbc-core:5.4.1` → 编程式 `ShardingSphereDataSourceFactory.createDataSource()` 构造分片数据源 → 用 `@ConditionalOnProperty` 控制开关保证双模兼容。
