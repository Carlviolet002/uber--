package com.carl.mall.order.flash;

import com.carl.mall.order.OrderApplication;
import com.carl.mall.order.flash.entity.FlashActivity;
import com.carl.mall.order.flash.entity.FlashItem;
import com.carl.mall.order.flash.entity.FlashStock;
import com.carl.mall.order.flash.mapper.FlashActivityMapper;
import com.carl.mall.order.flash.mapper.FlashItemMapper;
import com.carl.mall.order.flash.mapper.FlashStockMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 阶段 3/4 验收：mock 上下文装配、H2 建表、种子（1 活动 + 3 item）、按 item 预热、
 * 以及「未开启活动对用户端不可见」的硬门槛。
 */
@SpringBootTest(classes = OrderApplication.class, webEnvironment = SpringBootTest.WebEnvironment.MOCK)
class FlashContextTest {

    @Autowired private FlashInventory inventory;
    @Autowired private FlashActivityService activityService;
    @Autowired private FlashGrabService grabService;
    @Autowired private FlashActivityMapper activityMapper;
    @Autowired private FlashItemMapper itemMapper;
    @Autowired private FlashStockMapper stockMapper;

    @Test
    void mock模式装配与预热可用() {
        assertNotNull(inventory);
        assertNotNull(activityService);
        assertNotNull(grabService);

        activityService.preloadUpcoming();
        List<Map<String, Object>> list = grabService.activities();
        assertTrue(list.size() >= 3, "种子应播种 3 个商家报名项");
        assertTrue(list.stream().anyMatch(m -> Boolean.TRUE.equals(m.get("preloaded"))),
                "至少一项应完成预热");
        assertTrue(list.stream().anyMatch(m -> ((Number) m.get("remaining")).intValue() > 0),
                "预热后剩余库存应大于 0");
        FlashActivity seed = activityMapper.selectById(1L);
        assertNotNull(seed, "种子应创建 1 个平台活动");
        assertEquals(1, seed.getStatus(), "平台预置活动默认已开启");
    }

    @Test
    void 未开启的活动对用户端与抢购都不可见() {
        long fakeId = 999L;
        FlashActivity a = new FlashActivity();
        a.setId(fakeId);
        a.setTitle("未开启测试活动");
        a.setRound(1);
        a.setLimitPerUser(1);
        a.setStartAt(LocalDateTime.now().minusMinutes(5));
        a.setEndAt(LocalDateTime.now().plusHours(2));
        a.setStatus(0);   // 未开启
        a.setEnabled(1);
        activityMapper.insert(a);

        FlashItem it = new FlashItem();
        it.setActivityId(fakeId);
        it.setShopId(1L);
        it.setDishId(1L);
        it.setItemName("隐藏商品");
        it.setOriginPrice(new BigDecimal("8.80"));
        it.setFlashPrice(new BigDecimal("5.90"));
        it.setAuditStatus(1);
        it.setStatus(1);
        itemMapper.insert(it);

        FlashStock s = new FlashStock();
        s.setItemId(it.getId());
        s.setStock(10);
        s.setVersion(0);
        stockMapper.insert(s);

        activityService.preloadUpcoming();
        List<Map<String, Object>> list = grabService.activities();
        assertTrue(list.stream().noneMatch(m -> Objects.equals(m.get("activityId"), fakeId)),
                "status!=1 的活动绝不能出现在用户端");

        Map<String, Object> res = grabService.grab(1001L, it.getId(), null);
        assertEquals("REJECTED", res.get("status"), "未开启活动直接抢购也必须拒绝");
    }
}
