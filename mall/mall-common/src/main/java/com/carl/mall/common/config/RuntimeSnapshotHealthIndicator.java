package com.carl.mall.common.config;

import io.micrometer.core.instrument.MeterRegistry;
import java.lang.management.ManagementFactory;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

@Component
public class RuntimeSnapshotHealthIndicator implements HealthIndicator {
    private final MeterRegistry meters;

    public RuntimeSnapshotHealthIndicator(MeterRegistry meters) { this.meters = meters; }

    @Override public Health health() {
        Runtime vm = Runtime.getRuntime();
        var gc = ManagementFactory.getGarbageCollectorMXBeans().stream()
                .mapToLong(bean -> Math.max(0, bean.getCollectionCount())).sum();
        return Health.up().withDetail("heapMiB", (vm.totalMemory()-vm.freeMemory()) / 1048576)
                .withDetail("threads", ManagementFactory.getThreadMXBean().getThreadCount())
                .withDetail("gcCount", gc)
                .withDetail("connections", meters.find("hikaricp.connections.active").gauges().stream()
                        .mapToInt(gauge -> (int) gauge.value()).sum()).build();
    }
}
