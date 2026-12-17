package com.carl.mall.order.flash.service.inventory;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.carl.mall.order.flash.entity.FlashGrabLog;
import com.carl.mall.order.flash.mapper.FlashGrabLogMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
@ConditionalOnProperty(name="mall.mock.enabled", havingValue="false")
@RequiredArgsConstructor
@Slf4j
public class ReservationRecovery {
    private final RedisFlashInventory inventory;
    private final StringRedisTemplate redis;
    private final FlashGrabLogMapper logs;
    private final TransactionTemplate tx;

    @Scheduled(fixedDelayString="${mall.flash.recovery-ms:30000}")
    public void recover() {
        var entries = redis.opsForZSet().rangeByScore(RedisFlashInventory.PENDING,
                0, System.currentTimeMillis()-120000L, 0, 100);
        if (entries == null) return;
        for (String entry : entries) {
            try {
                String[] fields = entry.split(":");
                long item=Long.parseLong(fields[0]), user=Long.parseLong(fields[1]);
                int num=Integer.parseInt(fields[2]);
                long id=Long.parseLong(fields[3]);
                if (fields.length!=4 || num<=0) throw new IllegalArgumentException();
                // 事务内锁定读等待原插入提交或回滚。数据库异常不回补。
                Boolean committed = tx.execute(status -> logs.selectOne(new LambdaQueryWrapper<FlashGrabLog>()
                        .eq(FlashGrabLog::getUserId,user).eq(FlashGrabLog::getId,id).last("FOR UPDATE")) != null);
                if (Boolean.FALSE.equals(committed)) inventory.refundOnce(item,user,num,"orphan:"+id);
                inventory.confirmed(item,user,num,id);
            } catch (RuntimeException failure) {
                log.warn("预占核对暂未完成，保留标记等待重试",failure);
            }
        }
    }
}
