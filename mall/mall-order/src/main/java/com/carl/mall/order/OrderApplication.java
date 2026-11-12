package com.carl.mall.order;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.amqp.rabbit.annotation.EnableRabbit;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 订单服务启动类（端口 8083）
 */
@SpringBootApplication(scanBasePackages = "com.carl.mall")
// flash 包是「可整体拆出」的独立边界，其 Mapper 需一并纳入扫描；
// 有显式 @MapperScan 时 Spring Boot 的自动 Mapper 扫描器不生效，仅加 @Mapper 注解不够
@MapperScan({"com.carl.mall.order.mapper", "com.carl.mall.order.flash.mapper"})
@EnableScheduling
@EnableRabbit
public class OrderApplication {

    public static void main(String[] args) {
        SpringApplication.run(OrderApplication.class, args);
    }
}
