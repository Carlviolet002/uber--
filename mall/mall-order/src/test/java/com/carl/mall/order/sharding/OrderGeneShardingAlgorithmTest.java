package com.carl.mall.order.sharding;

import org.apache.shardingsphere.sharding.api.sharding.complex.ComplexKeysShardingValue;
import org.junit.jupiter.api.Test;

import java.util.Collection;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 订单精准路由算法单测（纯逻辑，无 Spring 上下文）。
 *
 * <p>覆盖：
 * <ol>
 *   <li>按 order_no 末位基因路由（奇数→_1，偶数→_0）</li>
 *   <li>按 user_id 直接取模路由</li>
 *   <li>两个键都带时优先 user_id（基因与 user_id 同源，结果应一致）</li>
 *   <li>无分片键 → 广播兜底</li>
 *   <li>库名 ds0/ds1 无下划线命名也能匹配</li>
 * </ol>
 */
class OrderGeneShardingAlgorithmTest {

    private final OrderGeneShardingAlgorithm alg = new OrderGeneShardingAlgorithm();

    private static final Collection<String> TABLES = List.of("t_order_0", "t_order_1");
    private static final Collection<String> DATABASES = List.of("ds0", "ds1");

    @Test
    void routeByOrderNoGeneOdd() {
        // 订单号末位 1（奇数基因）→ t_order_1
        ComplexKeysShardingValue<Comparable<?>> value =
                new ComplexKeysShardingValue<>("t_order",
                        Map.of("order_no", List.of("202612031200123451")), Map.of());
        assertEquals("t_order_1", alg.doSharding(TABLES, value).iterator().next());
    }

    @Test
    void routeByOrderNoGeneEven() {
        // 订单号末位 0（偶数基因）→ t_order_0
        ComplexKeysShardingValue<Comparable<?>> value =
                new ComplexKeysShardingValue<>("t_order",
                        Map.of("order_no", List.of("202612031200123450")), Map.of());
        assertEquals("t_order_0", alg.doSharding(TABLES, value).iterator().next());
    }

    @Test
    void routeByUserId() {
        // user_id=1001（奇）→ t_order_1；user_id=1002（偶）→ t_order_0
        ComplexKeysShardingValue<Comparable<?>> odd =
                new ComplexKeysShardingValue<>("t_order",
                        Map.of("user_id", List.of(1001L)), Map.of());
        assertEquals("t_order_1", alg.doSharding(TABLES, odd).iterator().next());

        ComplexKeysShardingValue<Comparable<?>> even =
                new ComplexKeysShardingValue<>("t_order",
                        Map.of("user_id", List.of(1002L)), Map.of());
        assertEquals("t_order_0", alg.doSharding(TABLES, even).iterator().next());
    }

    @Test
    void bothKeysPreferUserId() {
        // user_id=1001 与订单号末位基因=1 一致 → 都命中 t_order_1
        ComplexKeysShardingValue<Comparable<?>> value =
                new ComplexKeysShardingValue<>("t_order",
                        Map.of("user_id", List.of(1001L), "order_no", List.of("202612031200123451")), Map.of());
        assertEquals("t_order_1", alg.doSharding(TABLES, value).iterator().next());
    }

    @Test
    void noShardingKeyFallbackBroadcast() {
        // 无分片键 → 广播全部目标
        ComplexKeysShardingValue<Comparable<?>> value =
                new ComplexKeysShardingValue<>("t_order", Map.of(), Map.of());
        assertEquals(2, alg.doSharding(TABLES, value).size());
    }

    @Test
    void routeDatabaseWithoutUnderscore() {
        // 库名 ds0/ds1 无下划线，也能按后缀匹配
        ComplexKeysShardingValue<Comparable<?>> odd =
                new ComplexKeysShardingValue<>("t_order",
                        Map.of("user_id", List.of(1001L)), Map.of());
        assertEquals("ds1", alg.doSharding(DATABASES, odd).iterator().next());

        ComplexKeysShardingValue<Comparable<?>> even =
                new ComplexKeysShardingValue<>("t_order",
                        Map.of("order_no", List.of("202612031200123450")), Map.of());
        assertEquals("ds0", alg.doSharding(DATABASES, even).iterator().next());
    }

    @Test
    void invalidOrderNoFallbackBroadcast() {
        // 非法订单号（长度不足）→ 广播兜底
        ComplexKeysShardingValue<Comparable<?>> value =
                new ComplexKeysShardingValue<>("t_order",
                        Map.of("order_no", List.of("SHORT")), Map.of());
        Collection<String> result = alg.doSharding(TABLES, value);
        assertTrue(result.containsAll(TABLES));
    }

    @Test
    void negativeUserIdRoutesByFloorMod() {
        // 负数 user_id：Java 的 % 会得到 -1（非法后缀 → 误落第一个分片），
        // 必须用 Math.floorMod：-1 → 1，-2 → 0，与生成端 genOrderNo 保持一致。
        ComplexKeysShardingValue<Comparable<?>> minusOne =
                new ComplexKeysShardingValue<>("t_order",
                        Map.of("user_id", List.of(-1L)), Map.of());
        assertEquals("t_order_1", alg.doSharding(TABLES, minusOne).iterator().next());

        ComplexKeysShardingValue<Comparable<?>> minusTwo =
                new ComplexKeysShardingValue<>("t_order",
                        Map.of("user_id", List.of(-2L)), Map.of());
        assertEquals("t_order_0", alg.doSharding(TABLES, minusTwo).iterator().next());
    }
}
