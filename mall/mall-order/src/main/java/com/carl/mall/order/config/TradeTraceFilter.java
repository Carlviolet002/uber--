package com.carl.mall.order.config;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import org.slf4j.MDC;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class TradeTraceFilter extends OncePerRequestFilter {
    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws IOException, ServletException {
        String id = req.getHeader("X-Trace-Id");
        if (id == null || !id.matches("[0-9a-f-]{36}")) id = java.util.UUID.randomUUID().toString();
        try (var ignored = MDC.putCloseable("tradeTrace", id)) {
            chain.doFilter(req, res);
        }
    }
}
