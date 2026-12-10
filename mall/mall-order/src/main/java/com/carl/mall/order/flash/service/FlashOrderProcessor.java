package com.carl.mall.order.flash.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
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

    private final OrderService orderService;
    private final FlashStockMapper stockMapper;
    private final FlashGrabLogMapper grabLogMapper;
    private final FlashInventory inventory;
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
            String orderNo = (String) r.get("orderNo");

            updateSold(event.getItemId(), event.getNum());
            updateLog(event.getUserId(), event.getIdempotentKey(), 1, orderNo);

            FlashOrderResult res = new FlashOrderResult();
            res.setStatus("success");
            res.setItemId(event.getItemId());
            res.setUserId(event.getUserId());
            res.setOrderNo(orderNo);
            push.pushResult(event.getUserId(), res);
        } catch (Exception e) {
            log.warn("[flash-order] 落单失败 userId={} item={} err={}", event.getUserId(), event.getItemId(), e.getMessage());
            inventory.refund(event.getItemId(), event.getUserId(), event.getNum());
            Long avail = inventory.getAvailable(event.getItemId());
            push.pushStock(event.getItemId(), avail);
            updateLog(event.getUserId(), event.getIdempotentKey(), 2, null);

            FlashOrderResult res = new FlashOrderResult();
            res.setStatus("fail");
            res.setItemId(event.getItemId());
            res.setUserId(event.getUserId());
            res.setMessage("抢购失败，请重试");
            push.pushResult(event.getUserId(), res);
        }
    }

    /** 乐观锁更新库存账本：available -= num, sold += num */
    private void updateSold(Long itemId, int num) {
        FlashStock stock = stockMapper.selectOne(
                new LambdaQueryWrapper<FlashStock>().eq(FlashStock::getItemId, itemId));
        if (stock == null) {
            return;
        }
        int rows = stockMapper.update(null, new LambdaUpdateWrapper<FlashStock>()
                .eq(FlashStock::getItemId, itemId)
                .eq(FlashStock::getVersion, stock.getVersion())
                .setSql("available = available - " + num + ", sold = sold + " + num + ", version = version + 1"));
        if (rows == 0) {
            // 并发冲突兜底：直接按数量重算
            stockMapper.update(null, new LambdaUpdateWrapper<FlashStock>()
                    .eq(FlashStock::getItemId, itemId)
                    .setSql("available = available - " + num + ", sold = sold + " + num));
        }
    }

    private void updateLog(Long userId, String key, int status, String orderNo) {
        FlashGrabLog log = grabLogMapper.selectOne(new LambdaQueryWrapper<FlashGrabLog>()
                .eq(FlashGrabLog::getUserId, userId)
                .eq(FlashGrabLog::getIdempotentKey, key));
        if (log != null) {
            // 🔴 分片表 UPDATE 必须用分片键 user_id 定位，保证 ShardingSphere 路由到正确分片。
            //    改前用 updateById(log)（仅按雪花 id 条件）在分片环境下更新落空：
            //    DB 里订单成功落库但 grab_log 永远 status=0(pending)，result 接口查不到成功状态。
            FlashGrabLog update = new FlashGrabLog();
            update.setStatus(status);
            update.setOrderNo(orderNo);
            grabLogMapper.update(update, new LambdaUpdateWrapper<FlashGrabLog>()
                    .eq(FlashGrabLog::getUserId, userId)
                    .eq(FlashGrabLog::getIdempotentKey, key));
        }
    }
}
