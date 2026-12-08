package com.carl.mall.order.sharding;

import org.apache.shardingsphere.sharding.api.sharding.complex.ComplexKeysShardingAlgorithm;
import org.apache.shardingsphere.sharding.api.sharding.complex.ComplexKeysShardingValue;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 订单精准路由算法（CLASS_BASED + COMPLEX 策略）。
 *
 * <p>支持两个分片键：
 * <ul>
 *   <li>{@code user_id}：直接 % 2 路由（主路径，下单/用户订单列表）。</li>
 *   <li>{@code order_no}：从末位基因解析 % 2 路由（按订单号查询，精准命中单片）。</li>
 * </ul>
 * 两者都带时优先 user_id（更可靠）；都不带时返回全部目标（广播兜底）。
 *
 * <p>基因规则：订单号末位 = user_id % 2，由 OrderService.persistOrder 生成时嵌入；
 * 与分片算法 MOD 2 同源。availableTargetNames 在库策略下是 ds0/ds1，表策略下是 t_order_0/t_order_1，
 * 故后缀匹配同时兼容 {@code _0/_1} 与 {@code 0/1} 两种命名。
 */
public class OrderGeneShardingAlgorithm implements ComplexKeysShardingAlgorithm<Comparable<?>> {

    private static final String COLUMN_USER_ID = "user_id";
    private static final String COLUMN_ORDER_NO = "order_no";

    @Override
    public Collection<String> doSharding(Collection<String> availableTargetNames,
                                         ComplexKeysShardingValue<Comparable<?>> shardingValue) {
        Map<String, Collection<Comparable<?>>> values = shardingValue.getColumnNameAndShardingValuesMap();
        Collection<Comparable<?>> userIds = values.get(COLUMN_USER_ID);
        Collection<Comparable<?>> orderNos = values.get(COLUMN_ORDER_NO);

        Set<String> result = new LinkedHashSet<>();

        // 1. 优先 user_id：直接取模
        //    必须用 Math.floorMod：Java 的 % 对负数返回负数（-1 % 2 = -1），
        //    会得到非法后缀 _-1 → 匹配失败 → 兜底落到第一个分片，造成路由错片；
        //    生成端（OrderService.genOrderNo）用的正是 Math.floorMod，两端必须一致。
        if (userIds != null && !userIds.isEmpty()) {
            for (Comparable<?> v : userIds) {
                result.add(routeByMod(availableTargetNames, Math.floorMod(toLong(v), 2)));
            }
            return result;
        }

        // 2. 退而求其次：订单号末位基因
        if (orderNos != null && !orderNos.isEmpty()) {
            for (Comparable<?> v : orderNos) {
                String no = String.valueOf(v);
                if (no.length() >= 18 && Character.isDigit(no.charAt(no.length() - 1))) {
                    int gene = Character.getNumericValue(no.charAt(no.length() - 1)) % 2;
                    result.add(routeByMod(availableTargetNames, gene));
                } else {
                    return availableTargetNames;  // 非法订单号 → 广播兜底
                }
            }
            return result;
        }

        // 3. 都没有分片键 → 广播
        return availableTargetNames;
    }

    private long toLong(Comparable<?> v) {
        if (v instanceof Number) {
            return ((Number) v).longValue();
        }
        return Long.parseLong(String.valueOf(v));
    }

    /** 从可用目标中选后缀匹配 _0 / _1 或 0 / 1 的；匹配不到取第一个兜底。 */
    private String routeByMod(Collection<String> targets, long mod) {
        String suffix = "_" + mod;
        for (String t : targets) {
            if (t.endsWith(suffix)) {
                return t;
            }
        }
        // 兼容 ds0 / ds1 这种无下划线命名
        String plain = String.valueOf(mod);
        for (String t : targets) {
            if (t.endsWith(plain)) {
                return t;
            }
        }
        return targets.iterator().next();
    }
}
