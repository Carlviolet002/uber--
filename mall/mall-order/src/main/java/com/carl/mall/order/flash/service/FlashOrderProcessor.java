package com.carl.mall.order.flash.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.carl.mall.order.dto.CreateOrderDTO;
import com.carl.mall.order.flash.dto.FlashGrabEvent;
import com.carl.mall.order.flash.dto.FlashOrderResult;
import com.carl.mall.order.flash.entity.FlashGrabLog;
import com.carl.mall.order.flash.entity.FlashStock;
import com.carl.mall.order.flash.mapper.FlashGrabLogMapper;
import com.carl.mall.order.flash.mapper.FlashStockMapper;
import com.carl.mall.order.flash.service.inventory.FlashInventory;
import com.carl.mall.order.service.OrderService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * 组装真实订单并落库；成功回写库存账本，失败回补 Redis 库存
 */
@Slf4j
@Service
public class FlashOrderProcessor {
    @org.springframework.beans.factory.annotation.Autowired
    private com.carl.mall.order.flash.service.FlashSettlement settlement;

    @org.springframework.beans.factory.annotation.Autowired
    private org.springframework.transaction.support.TransactionTemplate transactions;

    private final OrderService orderService;
    private final FlashStockMapper stockMapper;
    private final FlashGrabLogMapper grabLogMapper;
    private final FlashInventory inventory;
    @org.springframework.beans.factory.annotation.Value("${mall.mock.enabled:true}")
    private boolean mock;
    private final FlashPushService push;

    public FlashOrderProcessor(OrderService orderService,
                              FlashStockMapper stockMapper,
                              FlashGrabLogMapper grabLogMapper,
                              FlashInventory inventory,
                              FlashPushService push) {
        this.orderService = orderService;
        this.stockMapper = stockMapper;
        this.grabLogMapper = grabLogMapper;
        this.inventory = inventory;
        this.push = push;
    }

    public void process(FlashGrabEvent event) {
        var current = grabLogMapper.selectOne(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<FlashGrabLog>()
                .eq(FlashGrabLog::getUserId, event.getUserId())
                .eq(FlashGrabLog::getIdempotentKey, event.getIdempotentKey()));
        if (current == null) throw new IllegalStateException("抢购流水未就绪");
        if (!Integer.valueOf(0).equals(current.getStatus())) return;
        String orderNo;
        try {
            CreateOrderDTO dto = new CreateOrderDTO();
            dto.setShopId(event.getShopId());
            dto.setDeliveryType("PICKUP"); // 秒杀默认到店自提，避开必填收货地址
            dto.setIdempotentKey(event.getIdempotentKey());
            dto.setActivityItemId(event.getItemId());
            dto.setFlashPrice(event.getFlashPrice());

            CreateOrderDTO.ItemDTO item = new CreateOrderDTO.ItemDTO();
            item.setDishId(event.getDishId());
            item.setNum(event.getNum());
            item.setPrice(event.getFlashPrice()); // 覆盖菜品原价，按秒杀价结算
            dto.setItems(List.of(item));

            Map<String, Object> r = orderService.create(event.getUserId(), dto);
            orderNo = (String) r.get("orderNo");
            if (orderNo == null) throw new IllegalStateException("订单结果未确认");
        } catch (com.carl.mall.common.exception.BizException e) {
            log.warn("[flash-order] 落单失败 userId={} item={} err={}", event.getUserId(), event.getItemId(), e.getMessage());
            boolean failed = Boolean.TRUE.equals(transactions.execute(tx -> {
                if (!updateLog(event.getUserId(), event.getIdempotentKey(), 2, null)) return false;
                settlement.refund(current, null);
                return true;
            }));
            if (!failed) return;


            FlashOrderResult res = new FlashOrderResult();
            res.setStatus("fail");
            res.setItemId(event.getItemId());
            res.setUserId(event.getUserId());
            res.setMessage("抢购失败，请重试");
            push.pushResult(event.getUserId(), res);
            return;
        }
        // 一旦订单提交，后续通知或账本异常不可触发退款。

        if (mock) updateSold(event.getItemId(), event.getNum());
        FlashOrderResult res = new FlashOrderResult();
        res.setStatus("success");
        res.setItemId(event.getItemId());
        res.setUserId(event.getUserId());
        res.setOrderNo(orderNo);
        push.pushResult(event.getUserId(), res);
    }

    /**
     * 更新库存账本：available -= num, sold += num —— 单条原子 UPDATE。
     *
     * <p>为什么不用乐观锁：Redis（Lua 脚本）已经做过一次原子扣减，这里只是把"这一单真的卖掉了"
     * 落进 DB 账本，扣减数量 num 是已知的，不需要先读后写。原实现是
     * {@code selectOne 读 version → update where version=旧值}（2 次往返），冲突时再补一条
     * <b>不带 version 条件</b>的盲更新（第 3 次往返）。单消费者串行时几乎不会走到兜底分支，
     * 但消费者并发提到 5-10 之后，同一个 itemId 的所有落单都在抢同一行，兜底分支会被高频繁命中，
     * 而它没有任何并发保护 —— 多线程同时执行就是超卖。
     * 改成一条 UPDATE 后：1 次往返，InnoDB 行锁天然串行，不存在超卖。</p>
     *
     * <p>{@code available >= num} 是守卫条件：Redis 已限量，正常不会扣成负数。一旦命中 0 行，
     * 说明账本与 Redis 不一致（或活动商品账本行缺失），只告警不重试 —— 交给
     * {@link com.carl.mall.order.flash.service.FlashReconcileTask} 对账修正，避免把异常放大成订单失败。</p>
     */
    private void updateSold(Long itemId, int num) {
        int rows = stockMapper.update(null, new LambdaUpdateWrapper<FlashStock>()
                .eq(FlashStock::getItemId, itemId)
                .ge(FlashStock::getAvailable, num)
                .setSql("available = available - " + num
                        + ", sold = sold + " + num
                        + ", version = version + 1"));
        if (rows == 0) {
            log.warn("[flash-stock] 账本扣减未命中 itemId={} num={}（账本行缺失或 available 不足），留给对账任务修正",
                    itemId, num);
        }
    }

    /**
     * 回写抢购流水状态。
     *
     * <p>🔴 分片表 UPDATE 必须用分片键 user_id 定位，保证 ShardingSphere 路由到正确分片。
     * 改前用 {@code updateById(log)}（只带雪花 id 条件）在分片环境下更新落空：
     * DB 里订单已成功落库，但 grab_log 永远 status=0(pending)，result 接口查不到成功状态。</p>
     *
     * <p>原实现先 {@code selectOne} 判存在再 update，多一次往返；UPDATE 对不存在的行本来就是
     * 0 行、无副作用，因此直接更新（少一次 DB 往返，落单吞吐直接受益）。</p>
     */
    private boolean updateLog(Long userId, String key, int status, String orderNo) {
        FlashGrabLog update = new FlashGrabLog();
        update.setStatus(status);
        update.setOrderNo(orderNo);
        int rows = grabLogMapper.update(update, new LambdaUpdateWrapper<FlashGrabLog>()
                .eq(FlashGrabLog::getUserId, userId)
                .eq(FlashGrabLog::getIdempotentKey, key).eq(FlashGrabLog::getStatus, 0));
        if (rows == 0) {
            log.warn("[flash-grab-log] 状态未回写 userId={} key={} status={}", userId, key, status);
        }
        return rows == 1;
    }
}
