package com.carl.mall.order.service;

import com.carl.mall.common.discovery.ServiceEndpointResolver;
import com.carl.mall.order.flash.config.FlashProperties;
import com.carl.mall.order.flash.service.FlashRateLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cloud.client.loadbalancer.LoadBalancerClient;
import org.springframework.cloud.client.DefaultServiceInstance;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DependencyRecoveryTest {
    @Test void discoveryFallbackAndRecovery() {
        ObjectProvider<LoadBalancerClient> provider=mock(ObjectProvider.class);
        var lb=mock(LoadBalancerClient.class);
        when(provider.getIfAvailable()).thenReturn(lb);
        var resolver=new ServiceEndpointResolver(provider);
        ReflectionTestUtils.setField(resolver,"useNacos",true);
        when(lb.choose("mall-shop")).thenThrow(new IllegalStateException("offline")).thenReturn(null)
                .thenReturn(new DefaultServiceInstance("new","mall-shop","127.0.0.1",8182,false));
        assertEquals("fallback",resolver.resolve("mall-shop","fallback"));
        assertEquals("fallback",resolver.resolve("mall-shop","fallback"));
        assertEquals("http://127.0.0.1:8182",resolver.resolve("mall-shop","fallback"));
    }

    @Test void redisUnavailableFallsBackToBoundedBucketAndRecovers() {
        var props=new FlashProperties();
        props.setRateLimitUser(1);
        props.setRateLimitGlobal(0);
        var limiter=new FlashRateLimiter(props,false);
        var template=mock(StringRedisTemplate.class);
        RedisScript<Long> script=mock(RedisScript.class);
        ReflectionTestUtils.setField(limiter,"redis",template);
        ReflectionTestUtils.setField(limiter,"tokenBucketScript",script);
        when(template.execute(eq(script),anyList(),any(Object[].class)))
                .thenThrow(new IllegalStateException("offline")).thenThrow(new IllegalStateException("offline"))
                .thenReturn(1L);
        assertTrue(limiter.allow(1L));
        assertFalse(limiter.allow(1L));
        assertTrue(limiter.allow(1L));
    }
}
