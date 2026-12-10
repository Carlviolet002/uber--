package com.carl.mall.order.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * 订单服务异步配置。
 *
 * <p>专用于 AFTER_COMMIT 监听器（状态日志 / outbox 登记）的独立线程池：
 * 让辅助写脱离 Tomcat 请求线程，请求线程在主事务提交、连接归还后立即返回，
 * 不再因同步执行辅助写而继续占用/争抢数据库连接池。</p>
 *
 * <p>有界线程池 + AbortPolicy：辅助写是「尽力而为」动作（失败仅 warn，有对账补偿兜底），
 * 队列满时直接拒绝并丢弃，避免无限堆积拖垮服务。监听器内部已 try-catch，异常不影响订单。</p>
 */
@Configuration
@EnableAsync
public class OrderAsyncConfig {

    public static final String ORDER_EVENT_EXECUTOR = "orderEventExecutor";

    @Bean(ORDER_EVENT_EXECUTOR)
    public Executor orderEventExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(12);
        executor.setQueueCapacity(2000);
        executor.setThreadNamePrefix("order-event-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        executor.initialize();
        return executor;
    }
}
