package com.carl.mall.order.flash;

import com.carl.mall.order.flash.config.FlashProperties;
import com.carl.mall.order.flash.entity.FlashActivity;
import com.carl.mall.order.flash.entity.FlashItem;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** item 维度：幂等预热 / 限购 / 并发不超卖 / 时段 / 幂等回补 */
class MockFlashInventoryTest {

    private MockFlashInventory inventory() {
        return new MockFlashInventory(new FlashProperties());
    }

    private FlashActivity activity() {
        return activity(LocalDateTime.now().minusMinutes(5), LocalDateTime.now().plusHours(2));
    }

    private FlashActivity activity(LocalDateTime startAt, LocalDateTime endAt) {
        FlashActivity a = new FlashActivity();
        a.setId(1L);
        a.setRound(1);
        a.setLimitPerUser(1);
        a.setStartAt(startAt);
        a.setEndAt(endAt);
        a.setStatus(1);
        a.setEnabled(1);
        return a;
    }

    private FlashItem item(long id) {
        FlashItem it = new FlashItem();
        it.setId(id);
        it.setActivityId(1L);
        it.setShopId(1L);
        it.setDishId(1L);
        it.setItemName("招牌麻辣烫");
        it.setOriginPrice(new BigDecimal("8.80"));
        it.setFlashPrice(new BigDecimal("5.90"));
        it.setStatus(1);
        return it;
    }

    private long grab(MockFlashInventory inv, long itemId, long userId, String txId) {
        return inv.grab(1L, itemId, 1, userId, txId);
    }

    @Test
    void 未预热时拒绝且不放行() {
        MockFlashInventory inv = inventory();
        assertEquals(-1L, grab(inv, 1L, 1001L, "tx-1"));
        assertEquals(null, inv.remaining(1L, 1));
    }

    @Test
    void 重复预热不得回弹已抢库存() {
        MockFlashInventory inv = inventory();
        inv.preload(activity(), item(1L), 60, 3600);
        assertEquals(Integer.valueOf(60), inv.remaining(1L, 1));
        assertEquals(1L, grab(inv, 1L, 1001L, "tx-1"));
        assertEquals(Integer.valueOf(59), inv.remaining(1L, 1));

        inv.preload(activity(), item(1L), 60, 3600);
        assertEquals(Integer.valueOf(59), inv.remaining(1L, 1), "重复预热把已抢库存还回来会直接超卖");
    }

    @Test
    void 运营改库存走差值调整而非重设() {
        MockFlashInventory inv = inventory();
        inv.preload(activity(), item(1L), 60, 3600);
        grab(inv, 1L, 1001L, "tx-1");
        inv.preload(activity(), item(1L), 70, 3600);
        assertEquals(Integer.valueOf(69), inv.remaining(1L, 1));
    }

    @Test
    void 限购按item维度且换账号可再抢() {
        MockFlashInventory inv = inventory();
        inv.preload(activity(), item(1L), 60, 3600);
        assertEquals(1L, grab(inv, 1L, 1001L, "tx-1"));
        assertEquals(-3L, grab(inv, 1L, 1001L, "tx-2"));
        assertEquals(1L, grab(inv, 1L, 1002L, "tx-3"));
    }

    @Test
    void 不同商家的商品库存与限购互相隔离() {
        MockFlashInventory inv = inventory();
        inv.preload(activity(), item(1L), 60, 3600);
        inv.preload(activity(), item(2L), 40, 3600);
        grab(inv, 1L, 1001L, "tx-1");
        assertEquals(Integer.valueOf(59), inv.remaining(1L, 1));
        assertEquals(Integer.valueOf(40), inv.remaining(2L, 1));
        assertEquals(1L, grab(inv, 2L, 1001L, "tx-2"), "同一用户可抢不同商品");
    }

    @Test
    void 时段未开始与已结束分别返回负一负二() {
        MockFlashInventory inv = inventory();
        inv.preload(activity(LocalDateTime.now().plusMinutes(10), LocalDateTime.now().plusHours(2)),
                item(1L), 10, 3600);
        assertEquals(-1L, grab(inv, 1L, 1001L, "tx-1"));

        MockFlashInventory inv2 = inventory();
        inv2.preload(activity(LocalDateTime.now().minusHours(2), LocalDateTime.now().minusHours(1)),
                item(1L), 10, 3600);
        assertEquals(-2L, grab(inv2, 1L, 1001L, "tx-2"));
    }

    @Test
    void 幂等回补只加回一次库存并撤销限购() {
        MockFlashInventory inv = inventory();
        inv.preload(activity(), item(1L), 60, 3600);
        grab(inv, 1L, 1001L, "tx-1");
        assertEquals(Integer.valueOf(59), inv.remaining(1L, 1));

        assertTrue(inv.refund(1L, 1, "tx-1"));
        assertEquals(Integer.valueOf(60), inv.remaining(1L, 1));
        assertFalse(inv.refund(1L, 1, "tx-1"), "重复回补不得再加库存");
        assertEquals(Integer.valueOf(60), inv.remaining(1L, 1));
        assertEquals(1L, grab(inv, 1L, 1001L, "tx-2"), "限购已撤销，可重新抢");
    }

    @Test
    void 一百并发抢六十库存恰好成交六十单() throws Exception {
        MockFlashInventory inv = inventory();
        inv.preload(activity(), item(1L), 60, 3600);

        int threads = 100;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        AtomicInteger success = new AtomicInteger();
        for (int i = 0; i < threads; i++) {
            final long uid = 10000L + i;
            pool.submit(() -> {
                try {
                    start.await();
                    if (grab(inv, 1L, uid, UUID.randomUUID().toString()) == 1L) {
                        success.incrementAndGet();
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    done.countDown();
                }
            });
        }
        start.countDown();
        assertTrue(done.await(10, TimeUnit.SECONDS));
        pool.shutdown();

        assertEquals(60, success.get(), "并发下不允许超卖");
        assertEquals(Integer.valueOf(0), inv.remaining(1L, 1));
    }
}
