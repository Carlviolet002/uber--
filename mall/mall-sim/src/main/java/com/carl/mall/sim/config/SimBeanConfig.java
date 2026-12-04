package com.carl.mall.sim.config;

import com.carl.mall.common.geo.GeoIndex;
import com.carl.mall.common.geo.MockGeoIndex;
import com.carl.mall.dispatch.mapper.DispatchConfigMapper;
import com.carl.mall.dispatch.strategy.GeoNearestStrategy;
import com.carl.mall.dispatch.strategy.HungarianBatchStrategy;
import com.carl.mall.dispatch.strategy.NearestStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.lang.reflect.Proxy;

/**
 * 仿真器专用 Bean 装配。
 *
 * <p>sim 不扫描 com.carl.mall.dispatch 包（避免引入 Web/MQ/持久化组件），
 * 因此在这里显式 @Bean 三个派单策略与内存 GEO 索引。</p>
 *
 * <p>11-18 优化：GeoNearestStrategy 构造器已改为需要 {@link DispatchConfigMapper}
 * （读 t_dispatch_config 热权重）。离线仿真没有 DB，这里用动态代理造一个
 * 永远返回 null 的 mapper —— hotWeight() 捕获后回退 sim yml 的 b-weights 默认值，
 * 既对齐当前生产策略签名，又不引入数据库依赖。</p>
 */
@Configuration
public class SimBeanConfig {

    @Bean
    public NearestStrategy nearestStrategy() {
        return new NearestStrategy();
    }

    @Bean
    public GeoNearestStrategy geoNearestStrategy() {
        return new GeoNearestStrategy(mockDispatchConfigMapper());
    }

    @Bean
    public HungarianBatchStrategy hungarianBatchStrategy() {
        return new HungarianBatchStrategy();
    }

    @Bean
    public GeoIndex simGeoIndex() {
        return new MockGeoIndex();
    }

    /** 离线 mock：所有 mapper 方法返回 null（selectOne → null → 策略走 @Value 默认权重）。 */
    @Bean
    public DispatchConfigMapper mockDispatchConfigMapper() {
        return (DispatchConfigMapper) Proxy.newProxyInstance(
                DispatchConfigMapper.class.getClassLoader(),
                new Class<?>[]{DispatchConfigMapper.class},
                (proxy, method, args) -> {
                    Class<?> rt = method.getReturnType();
                    if (rt == int.class) return 0;
                    if (rt == boolean.class) return false;
                    if (rt == long.class) return 0L;
                    return null; // selectOne / selectList 等 → null
                });
    }
}
