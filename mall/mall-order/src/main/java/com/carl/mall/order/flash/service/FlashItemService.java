package com.carl.mall.order.flash.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.carl.mall.common.discovery.ServiceEndpointResolver;
import com.carl.mall.common.exception.BizException;
import com.carl.mall.order.flash.dto.FlashItemDTO;
import com.carl.mall.order.flash.dto.FlashItemSignupDTO;
import com.carl.mall.order.flash.dto.FlashMenuVO;
import com.carl.mall.order.flash.entity.FlashActivity;
import com.carl.mall.order.flash.entity.FlashItem;
import com.carl.mall.order.flash.entity.FlashStock;
import com.carl.mall.order.flash.mapper.FlashActivityMapper;
import com.carl.mall.order.flash.mapper.FlashItemMapper;
import com.carl.mall.order.flash.mapper.FlashStockMapper;
import com.carl.mall.order.flash.service.inventory.FlashInventory;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 神抢手商家报名（真实菜品 + 真实优惠力度）
 */
@Slf4j
@Service
public class FlashItemService {

    private final FlashItemMapper itemMapper;
    private final FlashStockMapper stockMapper;
    private final FlashActivityMapper activityMapper;
    private final FlashInventory inventory;
    private final ServiceEndpointResolver resolver;
    private final ObjectMapper objectMapper;
    private final String shopUrl;

    private final SimpleClientHttpRequestFactory httpFactory = new SimpleClientHttpRequestFactory();

    public FlashItemService(FlashItemMapper itemMapper,
                           FlashStockMapper stockMapper,
                           FlashActivityMapper activityMapper,
                           FlashInventory inventory,
                           ServiceEndpointResolver resolver,
                           ObjectMapper objectMapper,
                           @Value("${mall.services.shop-url:http://localhost:8082}") String shopUrl) {
        this.itemMapper = itemMapper;
        this.stockMapper = stockMapper;
        this.activityMapper = activityMapper;
        this.inventory = inventory;
        this.resolver = resolver;
        this.objectMapper = objectMapper;
        this.shopUrl = shopUrl;
        this.httpFactory.setConnectTimeout(1000);
        this.httpFactory.setReadTimeout(2000);
    }

    private RestClient shopClient() {
        return RestClient.builder()
                .baseUrl(resolver.resolve("mall-shop", shopUrl))
                .requestFactory(httpFactory)
                .build();
    }

    /** 商家报名：选本店真实 dish + 真实优惠 + 真实库存 */
    @org.springframework.transaction.annotation.Transactional
    public Long signup(Long shopId, FlashItemSignupDTO dto) {
        validateTotal(dto.getTotal());
        FlashActivity act = activityMapper.selectById(dto.getActivityId());
        if (act == null || act.getDeleted() == 1) {
            throw new BizException("活动不存在");
        }
        if (act.getStatus() != 0 && act.getStatus() != 1) {
            throw new BizException("活动已开始或结束，无法报名");
        }
        // 一次拉取菜品列表，既做归属校验又回填菜名/原价快照
        Map<String, Object> dish = findDish(shopId, dto.getDishId());
        if (dish == null) {
            throw new BizException("菜品不属于该商家或不存在");
        }
        FlashItem item = new FlashItem();
        item.setActivityId(dto.getActivityId());
        item.setShopId(shopId);
        item.setDishId(dto.getDishId());
        item.setDishName(dish.get("name") == null ? null : String.valueOf(dish.get("name")));
        if (dish.get("price") != null) {
            item.setOriginPrice(new java.math.BigDecimal(String.valueOf(dish.get("price"))));
        }
        item.setFlashPrice(dto.getFlashPrice());
        item.setPerLimit(dto.getPerLimit() == null ? 1 : dto.getPerLimit());
        item.setStatus(0); // 待审核
        itemMapper.insert(item);

        stockMapper.insert(initialStock(item.getId(), dto.getTotal()));
        return item.getId();
    }

    static FlashStock initialStock(Long itemId, int total) {
        FlashStock stock = new FlashStock();
        stock.setItemId(itemId);
        stock.setTotal(total);
        stock.setAvailable(total);
        stock.setSold(0);
        stock.setVersion(0L);
        return stock;
    }

    /** 编辑报名项（仅活动未开启前） */
    @org.springframework.transaction.annotation.Transactional
    public void update(Long shopId, FlashItemSignupDTO dto) {
        if (dto.getTotal() != null) validateTotal(dto.getTotal());
        if (dto.getId() == null) {
            throw new BizException("活动项ID必填");
        }
        FlashItem item = itemMapper.selectById(dto.getId());
        if (item == null || !item.getShopId().equals(shopId)) {
            throw new BizException("活动项不存在或无权限");
        }
        FlashActivity act = activityMapper.selectById(item.getActivityId());
        if (act != null && act.getStatus() == 2) {
            throw new BizException("活动进行中，不可修改");
        }
        if (dto.getFlashPrice() != null) {
            item.setFlashPrice(dto.getFlashPrice());
        }
        if (dto.getPerLimit() != null) {
            item.setPerLimit(dto.getPerLimit());
        }
        itemMapper.updateById(item);
        if (dto.getTotal() != null) {
            FlashStock stock = stockMapper.selectOne(
                    new LambdaQueryWrapper<FlashStock>().eq(FlashStock::getItemId, item.getId()));
            if (stock != null && (stock.getSold() == null || stock.getSold() == 0)) {
                stock.setTotal(dto.getTotal());
                stock.setAvailable(dto.getTotal());
                stockMapper.updateById(stock);
            }
        }
    }

    private static void validateTotal(Integer total) {
        if (total == null || total <= 0) throw new BizException("报名库存必须大于零");
    }

    /** 我的报名项 */
    public List<FlashItemDTO> myItems(Long shopId) {
        List<FlashItem> items = itemMapper.selectList(
                new LambdaQueryWrapper<FlashItem>().eq(FlashItem::getShopId, shopId)
                        .orderByDesc(FlashItem::getCreateTime));
        List<FlashItemDTO> dtos = new ArrayList<>();
        for (FlashItem item : items) {
            dtos.add(toDTO(item));
        }
        return dtos;
    }

    /** 活动下的已上架项（用户端列表） */
    public List<FlashItemDTO> listByActivity(Long activityId) {
        List<FlashItem> items = itemMapper.selectList(
                new LambdaQueryWrapper<FlashItem>().eq(FlashItem::getActivityId, activityId)
                        .eq(FlashItem::getStatus, 1));
        List<FlashItemDTO> dtos = new ArrayList<>();
        for (FlashItem item : items) {
            dtos.add(toDTO(item));
        }
        return dtos;
    }

    /**
     * 秒杀菜单静态层：活动下已上架项的静态字段（CDN 可缓存）。
     * 与 listByActivity 的区别：只查 DB 配置字段，不查 Redis 实时库存，
     * 因此响应与秒杀进程无关，可安全缓存到 CDN/nginx 边缘节点。
     * 动态库存由 WS 推送（FlashWsHandler 订阅即推）。
     */
    public List<FlashMenuVO> listMenuByActivity(Long activityId) {
        List<FlashItem> items = itemMapper.selectList(
                new LambdaQueryWrapper<FlashItem>().eq(FlashItem::getActivityId, activityId)
                        .eq(FlashItem::getStatus, 1));
        List<FlashMenuVO> vos = new ArrayList<>();
        for (FlashItem item : items) {
            FlashMenuVO v = new FlashMenuVO();
            v.setId(item.getId());
            v.setActivityId(item.getActivityId());
            v.setShopId(item.getShopId());
            v.setDishId(item.getDishId());
            v.setDishName(item.getDishName());
            v.setOriginPrice(item.getOriginPrice());
            v.setFlashPrice(item.getFlashPrice());
            v.setPerLimit(item.getPerLimit());
            v.setStatus(item.getStatus());
            FlashStock stock = stockMapper.selectOne(
                    new LambdaQueryWrapper<FlashStock>().eq(FlashStock::getItemId, item.getId()));
            v.setTotal(stock == null ? 0 : stock.getTotal());
            vos.add(v);
        }
        return vos;
    }

    /** 管理端：活动下全部报名项（含待审/已上架/已下架），供审核列表使用 */
    public List<FlashItemDTO> listByActivityForAdmin(Long activityId) {
        List<FlashItem> items = itemMapper.selectList(
                new LambdaQueryWrapper<FlashItem>().eq(FlashItem::getActivityId, activityId)
                        .orderByAsc(FlashItem::getStatus).orderByDesc(FlashItem::getCreateTime));
        List<FlashItemDTO> dtos = new ArrayList<>();
        for (FlashItem item : items) {
            dtos.add(toDTO(item));
        }
        return dtos;
    }

    /** 管理端审核商家项 */
    public void audit(Long itemId, boolean pass) {
        FlashItem item = itemMapper.selectById(itemId);
        if (item == null) {
            throw new BizException("活动项不存在");
        }
        item.setStatus(pass ? 1 : 2);
        itemMapper.updateById(item);
    }

    /** WS 订阅校验：活动项是否已上架且所属活动进行中 */
    public boolean isActiveItem(Long itemId) {
        FlashItem item = itemMapper.selectById(itemId);
        if (item == null || item.getStatus() != 1) {
            return false;
        }
        FlashActivity act = activityMapper.selectById(item.getActivityId());
        return act != null && act.getStatus() == 2 && act.getDeleted() != 1;
    }

    public FlashItemDTO toDTO(FlashItem item) {
        FlashItemDTO d = new FlashItemDTO();
        d.setId(item.getId());
        d.setActivityId(item.getActivityId());
        d.setShopId(item.getShopId());
        d.setDishId(item.getDishId());
        d.setDishName(item.getDishName());
        d.setOriginPrice(item.getOriginPrice());
        d.setFlashPrice(item.getFlashPrice());
        d.setPerLimit(item.getPerLimit());
        d.setStatus(item.getStatus());
        FlashStock stock = stockMapper.selectOne(
                new LambdaQueryWrapper<FlashStock>().eq(FlashStock::getItemId, item.getId()));
        if (stock != null) {
            d.setTotal(stock.getTotal());
            d.setSold(stock.getSold());
            Integer redisAvail = inventory.getAvailable(item.getId()) == null
                    ? null : inventory.getAvailable(item.getId()).intValue();
            d.setStock(redisAvail != null ? redisAvail : (stock.getAvailable() == null ? 0 : stock.getAvailable()));
        } else {
            d.setStock(0);
        }
        return d;
    }

    /**
     * 从 shop 服务拉取该店菜品并查找指定 dishId（直连服务用 /shop/**，不带网关 /api 前缀）。
     * 返回菜品 Map（含 id/name/price）用于归属校验 + 快照回填；不属于或调用失败返回 null。
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> findDish(Long shopId, Long dishId) {
        try {
            String body = shopClient().get()
                    .uri("/shop/" + shopId + "/dishes")
                    .retrieve()
                    .body(String.class);
            Map<String, Object> resp = objectMapper.readValue(body, Map.class);
            Object data = resp.get("data");
            if (data instanceof List<?> list) {
                for (Object o : list) {
                    if (o instanceof Map<?, ?> m) {
                        Object id = m.get("id");
                        if (id != null && dishId != null &&
                                Long.parseLong(String.valueOf(id)) == dishId.longValue()) {
                            return (Map<String, Object>) m;
                        }
                    }
                }
            }
            return null;
        } catch (Exception e) {
            log.warn("[flash-item] 校验菜品归属失败 shop={} dish={} err={}", shopId, dishId, e.getMessage());
            return null;
        }
    }
}
