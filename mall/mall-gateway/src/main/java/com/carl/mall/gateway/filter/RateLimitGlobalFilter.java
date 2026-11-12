package com.carl.mall.gateway.filter;

import io.github.resilience4j.ratelimiter.RateLimiter;
import io.github.resilience4j.ratelimiter.RateLimiterConfig;
import io.github.resilience4j.ratelimiter.RateLimiterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 网关全局限流（方案 A：Resilience4j 本地令牌桶，零新增依赖）。
 *
 * <p>职责：控制「多少流量能进系统」，缓解峰谷冲击、保网关可用性；
 * 与 Redis Lua 防超卖、MQ 削峰是三道不可互替的防线。</p>
 *
 * <p>三个实现约束：<br>
 * ① 用编程式 API + 非阻塞 acquirePermission()，WebFlux 事件循环绝不能 waitForPermission；<br>
 * ② 不用 @RateLimiter 注解（AOP 在 WebFlux / private 自调用下失效，与 OP-2 同一个坑）；<br>
 * ③ order=-200 早于 JwtAuthFilter(-100)，拿不到 X-User-Id，因此只做全局 + 接口级配额；
 * 用户级限流需另起一个 order=-50 的 GlobalFilter。</p>
 */
@Slf4j
@Component
public class RateLimitGlobalFilter implements GlobalFilter, Ordered {

    private static final String FLASH_PREFIX = "/api/order/flash/";

    private final RateLimiter globalLimiter;
    private final RateLimiter flashLimiter;

    public RateLimitGlobalFilter(ObjectProvider<RateLimiterRegistry> registryProvider,
                                 @Value("${MALL_GATEWAY_GLOBAL_QPS:2000}") int globalQps,
                                 @Value("${MALL_GATEWAY_FLASH_QPS:500}") int flashQps) {
        RateLimiterRegistry registry = registryProvider.getIfAvailable();
        this.globalLimiter = build(registry, "gateway-global", globalQps);
        this.flashLimiter = build(registry, "gateway-flash", flashQps);
        log.info("[gateway] 限流已启用 globalQps={} flashQps={}（本地令牌桶，零新增依赖）",
                globalQps, flashQps);
    }

    private RateLimiter build(RateLimiterRegistry registry, String name, int qps) {
        RateLimiterConfig config = RateLimiterConfig.custom()
                .limitForPeriod(qps)
                .limitRefreshPeriod(Duration.ofSeconds(1))
                .timeoutDuration(Duration.ZERO)
                .build();
        // 优先用 starter 的 Registry（自动绑定 micrometer 指标，接 OP-5 Prometheus）；
        // 若自动装配未提供，则退回静态工厂，仍然零新增依赖
        return registry != null ? registry.rateLimiter(name, config) : RateLimiter.of(name, config);
    }

    @Override
    public int getOrder() {
        return -200;
    }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getPath();
        boolean flash = path.startsWith(FLASH_PREFIX);
        RateLimiter limiter = flash ? flashLimiter : globalLimiter;
        if (!limiter.acquirePermission()) {
            return tooManyRequests(exchange, flash);
        }
        return chain.filter(exchange);
    }

    /** 统一 JSON，与 JwtAuthFilter.unauthorized() 同款写法，避免前端按 code 解析时空 body */
    private Mono<Void> tooManyRequests(ServerWebExchange exchange, boolean flash) {
        exchange.getResponse().setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
        exchange.getResponse().getHeaders().setContentType(MediaType.APPLICATION_JSON);
        exchange.getResponse().getHeaders().set(HttpHeaders.RETRY_AFTER, "1");
        String msg = flash ? "秒杀太火爆，请稍后再试" : "系统繁忙，请稍后再试";
        String body = "{\"code\":429,\"msg\":\"" + msg + "\",\"data\":null}";
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        DataBuffer buffer = exchange.getResponse().bufferFactory().wrap(bytes);
        return exchange.getResponse().writeWith(Mono.just(buffer));
    }
}
