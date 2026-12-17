package com.carl.mall.sim.engine;

import com.carl.mall.sim.config.SimBeanConfig;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SimulationInvariantTest {
    @Test void sameInputAndNoLostOrders() {
        try (var context = new org.springframework.context.annotation.AnnotationConfigApplicationContext(
                SimBeanConfig.class, SimulationEngine.class)) {
            check(context.getBean(SimulationEngine.class));
        }
    }

    private void check(SimulationEngine engine) {
        int expected = -1;
        for (String strategy : new String[]{"A","B","C"}) {
            String[] row = engine.simulate(strategy, 3, 0.2, 42L);
            int created = Integer.parseInt(row[3]);
            if (expected == -1) expected = created;
            assertTrue(created > 0);
            assertEquals(expected,created);
            assertEquals(created,Integer.parseInt(row[4])+Integer.parseInt(row[17])+Integer.parseInt(row[21]));
            assertEquals("0",row[21],strategy);
        }
    }
}
