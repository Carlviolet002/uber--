package com.carl.mall.order.sharding;

import java.util.*;
import org.apache.shardingsphere.sharding.api.sharding.complex.*;

/** 无键读取由 ShardingSphere 归并。旧号必须查实际 route_slot 后再写。 */
public final class TradeAlgorithm implements ComplexKeysShardingAlgorithm<Comparable<?>> {
    @Override
    public Collection<String> doSharding(Collection<String> targets,
            ComplexKeysShardingValue<Comparable<?>> input) {
        var keys = input.getColumnNameAndShardingValuesMap();
        Set<Integer> slots = new LinkedHashSet<>();
        boolean grabs = "t_flash_grab_log".equalsIgnoreCase(input.getLogicTableName());
        if (!grabs && keys.containsKey("route_slot")) {
            for (var v : keys.get("route_slot")) slots.add(Integer.parseInt(v.toString()));
        } else if (!grabs && keys.containsKey("order_no")) {
            for (var v : keys.get("order_no")) {
                Integer slot = TradeRoute.decode(String.valueOf(v));
                if (slot == null) return targets;
                slots.add(slot);
            }
        } else if (keys.containsKey("user_id")) {
            if (!grabs) slots.add(TradeRoute.BIZ);
            for (var v : keys.get("user_id")) slots.add(TradeRoute.slot(Long.parseLong(v.toString()), true));
        }
        if (slots.isEmpty()) return targets;
        Set<String> result = new LinkedHashSet<>();
        for (int slot : slots) {
            String db = TradeRoute.database(slot);
            for (String target : targets) {
                if (target.equals(db) || (slot != TradeRoute.BIZ && target.startsWith("lab_") && target.endsWith("_" + slot)) || (slot == TradeRoute.BIZ
                        ? target.startsWith("biz_")
                        : target.startsWith("flash_") && target.endsWith("_" + slot / 2))) {
                    result.add(target);
                }
            }
        }
        if (result.isEmpty()) throw new IllegalStateException("No physical target for " + slots + " in " + targets);
        return result;
    }
}
