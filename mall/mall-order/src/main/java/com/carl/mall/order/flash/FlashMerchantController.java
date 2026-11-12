package com.carl.mall.order.flash;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.carl.mall.common.constant.CommonConstant;
import com.carl.mall.common.constant.RoleBitmask;
import com.carl.mall.common.exception.BizException;
import com.carl.mall.common.result.Result;
import com.carl.mall.order.flash.entity.FlashActivity;
import com.carl.mall.order.flash.entity.FlashItem;
import com.carl.mall.order.flash.entity.FlashStock;
import com.carl.mall.order.flash.mapper.FlashActivityMapper;
import com.carl.mall.order.flash.mapper.FlashItemMapper;
import com.carl.mall.order.flash.mapper.FlashStockMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 商家端推广：查看已开启活动、决定是否参与、提交本店商品与前后价格。
 * 归属校验：shopId 从 X-User-Id → t_shop.owner_user_id 解析，绝不信前端传参。
 */
@RestController
@RequestMapping("/order/flash/merchant")
@RequiredArgsConstructor
public class FlashMerchantController {

    private final FlashActivityMapper activityMapper;
    private final FlashItemMapper itemMapper;
    private final FlashStockMapper stockMapper;
    private final ObjectProvider<JdbcTemplate> jdbcProvider;

    @Value("${mall.mock.enabled:true}")
    private boolean mock;

    private void checkShop(long roles) {
        if (!RoleBitmask.has(roles, RoleBitmask.SHOP)) {
            throw new BizException(403, "无权限");
        }
    }

    /** real：按账号查关联店铺；mock 的 H2 无 t_shop，演示回退到种子店铺 1 */
    private Long resolveShopId(Long userId) {
        JdbcTemplate jdbc = jdbcProvider.getIfAvailable();
        if (jdbc != null) {
            try {
                List<Long> ids = jdbc.queryForList(
                        "SELECT id FROM t_shop WHERE owner_user_id = ? LIMIT 1", Long.class, userId);
                if (!ids.isEmpty()) return ids.get(0);
            } catch (Exception ignored) {
                // mock 模式表不存在，走下面的回退
            }
        }
        if (mock) return 1L;
        throw new BizException(403, "未找到关联店铺");
    }

    /** 只返回已开启(status=1)的活动，附带本店是否已参与 */
    @GetMapping("/activities")
    public Result<List<Map<String, Object>>> activities(
            @RequestHeader(CommonConstant.HEADER_USER_ID) Long userId,
            @RequestHeader(CommonConstant.HEADER_USER_ROLES) long roles) {
        checkShop(roles);
        Long shopId = resolveShopId(userId);
        List<FlashActivity> acts = activityMapper.selectList(new LambdaQueryWrapper<FlashActivity>()
                .eq(FlashActivity::getStatus, 1)
                .eq(FlashActivity::getEnabled, 1)
                .orderByDesc(FlashActivity::getId));
        List<Map<String, Object>> out = new ArrayList<>();
        for (FlashActivity a : acts) {
            Map<String, Object> m = new HashMap<>();
            m.put("id", a.getId());
            m.put("title", a.getTitle());
            m.put("startAt", a.getStartAt() == null ? null : a.getStartAt().toString());
            m.put("endAt", a.getEndAt() == null ? null : a.getEndAt().toString());
            Long cnt = itemMapper.selectCount(new LambdaQueryWrapper<FlashItem>()
                    .eq(FlashItem::getActivityId, a.getId())
                    .eq(FlashItem::getShopId, shopId)
                    .eq(FlashItem::getStatus, 1));
            m.put("joined", cnt != null && cnt > 0);
            out.add(m);
        }
        return Result.ok(out);
    }

    @GetMapping("/items")
    public Result<List<FlashItem>> items(
            @RequestHeader(CommonConstant.HEADER_USER_ID) Long userId,
            @RequestHeader(CommonConstant.HEADER_USER_ROLES) long roles,
            @RequestParam(required = false) Long activityId) {
        checkShop(roles);
        Long shopId = resolveShopId(userId);
        LambdaQueryWrapper<FlashItem> q = new LambdaQueryWrapper<FlashItem>()
                .eq(FlashItem::getShopId, shopId);
        if (activityId != null) q.eq(FlashItem::getActivityId, activityId);
        q.orderByDesc(FlashItem::getId);
        return Result.ok(itemMapper.selectList(q));
    }

    /** 参与活动：提交商品 + 优惠前后价 + 库存（当前不审核，提交即生效） */
    @PostMapping("/items")
    public Result<Map<String, Object>> apply(
            @RequestHeader(CommonConstant.HEADER_USER_ID) Long userId,
            @RequestHeader(CommonConstant.HEADER_USER_ROLES) long roles,
            @RequestBody Map<String, Object> body) {
        checkShop(roles);
        Long shopId = resolveShopId(userId);
        Long activityId = num(body.get("activityId"));
        FlashActivity a = activityId == null ? null : activityMapper.selectById(activityId);
        if (a == null || a.getStatus() == null || a.getStatus() != 1) {
            throw new BizException("活动未开启，无法参与");
        }
        BigDecimal origin = dec(body.get("originPrice"));
        BigDecimal flash = dec(body.get("flashPrice"));
        Long dishId = num(body.get("dishId"));
        validatePrice(origin, flash, dishId);
        int stock = body.get("stock") == null ? 0 : Integer.parseInt(String.valueOf(body.get("stock")));
        if (stock <= 0) throw new BizException("参与库存必须大于 0");

        FlashItem item = new FlashItem();
        item.setActivityId(activityId);
        item.setShopId(shopId);
        item.setDishId(dishId);
        item.setItemName(String.valueOf(body.getOrDefault("itemName", "秒杀商品")));
        item.setOriginPrice(origin);
        item.setFlashPrice(flash);
        item.setAuditStatus(1);
        item.setStatus(1);
        itemMapper.insert(item);

        FlashStock s = new FlashStock();
        s.setItemId(item.getId());
        s.setStock(stock);
        s.setVersion(0);
        stockMapper.insert(s);
        return Result.ok(Map.of("itemId", item.getId(), "status", 1));
    }

    /** 修改报名项：仅本店可改；库存变化由预热的 appliedStock 差值自动调整 */
    @PutMapping("/items/{id}")
    public Result<Void> update(
            @RequestHeader(CommonConstant.HEADER_USER_ID) Long userId,
            @RequestHeader(CommonConstant.HEADER_USER_ROLES) long roles,
            @PathVariable("id") Long id,
            @RequestBody Map<String, Object> body) {
        checkShop(roles);
        Long shopId = resolveShopId(userId);
        FlashItem item = itemMapper.selectById(id);
        if (item == null || !shopId.equals(item.getShopId())) {
            throw new BizException(403, "无权修改该报名项");
        }
        BigDecimal origin = body.get("originPrice") == null ? item.getOriginPrice() : dec(body.get("originPrice"));
        BigDecimal flash = body.get("flashPrice") == null ? item.getFlashPrice() : dec(body.get("flashPrice"));
        validatePrice(origin, flash, item.getDishId());
        item.setOriginPrice(origin);
        item.setFlashPrice(flash);
        if (body.get("itemName") != null) item.setItemName(String.valueOf(body.get("itemName")));
        itemMapper.updateById(item);
        if (body.get("stock") != null) {
            int stock = Integer.parseInt(String.valueOf(body.get("stock")));
            FlashStock s = stockMapper.selectById(id);
            if (s != null) {
                s.setStock(stock);
                stockMapper.updateById(s);
            }
        }
        return Result.ok();
    }

    /** 退出活动：下架本店报名项（不建独立参与表，以是否存在生效 item 判断） */
    @DeleteMapping("/items/{id}")
    public Result<Void> quit(
            @RequestHeader(CommonConstant.HEADER_USER_ID) Long userId,
            @RequestHeader(CommonConstant.HEADER_USER_ROLES) long roles,
            @PathVariable("id") Long id) {
        checkShop(roles);
        Long shopId = resolveShopId(userId);
        FlashItem item = itemMapper.selectById(id);
        if (item == null || !shopId.equals(item.getShopId())) {
            throw new BizException(403, "无权操作该报名项");
        }
        item.setStatus(2);
        itemMapper.updateById(item);
        return Result.ok();
    }

    /** 防虚标原价：优惠后价必须低于优惠前价；real 下再校验原价与菜品真实价的偏差 */
    private void validatePrice(BigDecimal origin, BigDecimal flash, Long dishId) {
        if (origin == null || flash == null || flash.compareTo(BigDecimal.ZERO) <= 0
                || flash.compareTo(origin) >= 0) {
            throw new BizException("优惠后价必须大于 0 且低于优惠前价");
        }
        if (!mock && dishId != null) {
            JdbcTemplate jdbc = jdbcProvider.getIfAvailable();
            if (jdbc != null) {
                try {
                    BigDecimal real = jdbc.queryForObject(
                            "SELECT price FROM t_dish WHERE id = ?", BigDecimal.class, dishId);
                    if (real != null && origin.compareTo(real.multiply(new BigDecimal("1.2"))) > 0) {
                        throw new BizException("优惠前价不得高于菜品原价 20%");
                    }
                } catch (BizException e) {
                    throw e;
                } catch (Exception ignored) {
                    // 菜品表不可用时跳过增强校验
                }
            }
        }
    }

    private Long num(Object o) {
        return o == null ? null : Long.valueOf(String.valueOf(o));
    }

    private BigDecimal dec(Object o) {
        return o == null ? null : new BigDecimal(String.valueOf(o));
    }
}
