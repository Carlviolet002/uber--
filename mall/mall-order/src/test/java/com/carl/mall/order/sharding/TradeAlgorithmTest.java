package com.carl.mall.order.sharding;

import java.util.*;
import org.apache.shardingsphere.sharding.api.sharding.complex.ComplexKeysShardingValue;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TradeAlgorithmTest {
    private final TradeAlgorithm algorithm = new TradeAlgorithm();
    private final List<String> databases = List.of("biz", "ds0", "ds1");

    private Set<String> route(String table, String column, Comparable<?> key, List<String> targets) {
        ComplexKeysShardingValue<Comparable<?>> value = new ComplexKeysShardingValue<>(table,
                Map.of(column, List.of(key)), Map.of());
        return Set.copyOf(algorithm.doSharding(targets, value));
    }

    @Test void allFiveSlots() {
        for (int i = 0; i <= 4; i++) {
            String db = i == 4 ? "biz" : "ds" + (i % 2);
            String no = "20261217080000012345" + i;
            assertEquals(Set.of(db), route("t_order","order_no",no,databases));
            for (String table : List.of("t_order","t_order_detail","t_outbox","t_payment_mock","t_order_status_log")) {
                assertEquals(Set.of(db), route(table,"route_slot",i,databases));
                String name = i == 4 ? "biz_"+table : "flash_"+table+"_"+i/2;
                assertEquals(Set.of(name), route(table,"route_slot",i,
                        List.of("biz_"+table,"flash_"+table+"_0","flash_"+table+"_1")));
            }
        }
    }

    @Test void snowflakesWithZeroSequenceUseAllSlots() {
        Set<Integer> slots = new HashSet<>();
        for (long ms = 100000; ms < 100004; ms++) {
            long uid = (ms << 22) | (1L << 12);
            slots.add(TradeRoute.slot(uid, true));
            assertEquals(4, TradeRoute.slot(uid, false));
        }
        assertEquals(Set.of(0,1,2,3), slots);
        assertEquals(0, TradeRoute.slot(391794633992048640L, true));
    }

    @Test void userQueriesIncludeOrdinaryAndOneFlashDatabase() {
        assertEquals(Set.of("biz","ds1"),route("t_order","user_id",-1L,databases));
        assertEquals(Set.of("ds1"),route("t_flash_grab_log","user_id",-1L,databases));
        assertEquals(Set.of("flash_t_flash_grab_log_1"),route("t_flash_grab_log","user_id",2L,
                List.of("flash_t_flash_grab_log_0","flash_t_flash_grab_log_1")));
    }

    @Test void singleProfileDisablesSharding() throws java.io.IOException {
        var loader = new org.springframework.boot.env.YamlPropertySourceLoader();
        var properties = loader.load("single", new org.springframework.core.io.ClassPathResource("application-single.yml")).get(0);
        assertEquals(Boolean.FALSE, properties.getProperty("mall.sharding.enabled"));
        assertTrue(properties.getProperty("spring.datasource.url").toString().contains(":3309/"));
    }

    @Test void legacyAndInvalid() {
        assertEquals(Set.copyOf(databases),route("t_order","order_no","202612170800001234561",databases));
        assertThrows(IllegalArgumentException.class, () -> route("t_order","route_slot",5,databases));
        assertThrows(IllegalStateException.class, () -> route("t_order","route_slot",3,List.of("ds0")));
    }
}
