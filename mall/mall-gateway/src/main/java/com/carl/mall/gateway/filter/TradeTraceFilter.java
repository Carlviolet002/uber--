package com.carl.mall.gateway.filter;

import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.gateway.filter.*;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

@Component
@Slf4j
public class TradeTraceFilter implements GlobalFilter, Ordered {
    @Override public int getOrder() { return Ordered.HIGHEST_PRECEDENCE + 5; }

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String id = java.util.UUID.randomUUID().toString();
        var request = exchange.getRequest().mutate().headers(h -> h.set("X-Trace-Id",id)).build();
        exchange.getResponse().getHeaders().set("X-Trace-Id",id);
        long start = System.nanoTime();
        return chain.filter(exchange.mutate().request(request).build()).doFinally(signal ->
                log.debug("trace={} status={} elapsedMs={}",id,exchange.getResponse().getStatusCode(),
                        (System.nanoTime()-start)/1_000_000));
    }
}
