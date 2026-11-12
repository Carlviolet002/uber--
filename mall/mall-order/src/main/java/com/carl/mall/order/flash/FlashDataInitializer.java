package com.carl.mall.order.flash;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

/**
 * 秒杀启动入口：幂等播种 + 重启兜底预热。
 * 双模共用，不加 @ConditionalOnProperty（两个 profile 行为一致，且 seed 自身幂等）。
 */
@Component
@RequiredArgsConstructor
public class FlashDataInitializer implements CommandLineRunner {

    private final FlashSeedService seedService;
    private final FlashActivityService activityService;

    @Override
    public void run(String... args) {
        seedService.seed();
        activityService.restoreOnStartup();
    }
}
