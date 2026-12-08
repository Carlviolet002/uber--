package com.carl.mall.chat.sharding;

import org.apache.shardingsphere.sharding.api.sharding.complex.ComplexKeysShardingAlgorithm;
import org.apache.shardingsphere.sharding.api.sharding.complex.ComplexKeysShardingValue;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 聊天消息分片算法：按 session_id 取模 2。
 *
 * <p>为什么不用内置 MOD：ShardingSphere 5.4.1 把 {@code MOD} 识别为 auto-table 算法，
 * 配置在普通 {@code tables} 上会抛
 * {@code ShardingAlgorithmInitializationException: can not use auto sharding algorithm}。
 * 故用 CLASS_BASED + COMPLEX 自己实现，行为等价且不受该限制。
 *
 * <p>兼容两种目标命名：
 * <ul>
 *   <li>表：{@code t_chat_message_0 / _1}</li>
 *   <li>库：{@code ds0 / ds1}</li>
 * </ul>
 */
public class ChatSessionShardingAlgorithm implements ComplexKeysShardingAlgorithm<Comparable<?>> {

    private static final String COLUMN_SESSION_ID = "session_id";

    @Override
    public Collection<String> doSharding(Collection<String> availableTargetNames,
                                         ComplexKeysShardingValue<Comparable<?>> shardingValue) {
        Map<String, Collection<Comparable<?>>> values = shardingValue.getColumnNameAndShardingValuesMap();
        Collection<Comparable<?>> sessionIds = values.get(COLUMN_SESSION_ID);

        if (sessionIds == null || sessionIds.isEmpty()) {
            return availableTargetNames;   // 无分片键 → 广播（如 UPDATE ... WHERE id = ?）
        }

        Set<String> result = new LinkedHashSet<>();
        for (Comparable<?> v : sessionIds) {
            // 用 floorMod：Java 的 % 对负数返回负数（-1 % 2 = -1），会得到非法后缀 _-1
            result.add(routeByMod(availableTargetNames, Math.floorMod(toLong(v), 2)));
        }
        return result;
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
        String plain = String.valueOf(mod);
        for (String t : targets) {
            if (t.endsWith(plain)) {
                return t;
            }
        }
        return targets.iterator().next();
    }
}
