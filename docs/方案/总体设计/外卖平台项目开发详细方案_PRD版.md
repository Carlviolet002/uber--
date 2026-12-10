# 类美团外卖平台 — 毕业设计项目开发方案（PRD 版）
# Claude Code 开发规范文档 v1.0

**文档版本**: v1.0  
**创建日期**: 2026-10-18  
**项目代号**: mall-dispatch  
**状态**: 已确认所有需求，可直接进入开发  
**开发工具**: Claude Code  
**PRD Generator版本**: v4.0  

> **本文档是 Claude Code 开发的唯一真相源。**

---

## 1. 项目概述与目标

### 1.1 项目背景

**为什么做这个项目？**

这是一个计算机专业本科毕业设计项目，核心目标不是"做一个外卖系统"，而是**验证派单调度算法的性能差异**。

传统外卖系统（如苍穹外卖）的派单是管理员手动指派，缺乏自动化和智能化。本项目通过实现三种派单策略（A/B/C），在相同业务场景下进行量化对比实验，为即时配送调度算法研究提供实验平台。

**与苍穹外卖的本质区别：**
- 苍穹外卖：派单是管理员手动指派，无算法对比
- 本项目：自动派单 + 三策略量化对比 + 仿真器实验

### 1.2 V1 核心目标

**一句话定位：**  
基于 Spring Cloud Alibaba 的微服务外卖平台，核心是派单调度算法的量化对比实验。

**量化指标：**
- 完成 5 个微服务的完整业务闭环
- 实现 3 种派单策略（贪心/Redis GEO/匈牙利算法）
- 仿真器输出 4×3×3=36 组对比实验数据
- 论文第 5 章实验数据齐全

### 1.3 目标用户

| 角色 | role 字段值 | 特征 | 核心需求 |
|---|---|---|---|
| 普通用户 | USER | 点外卖的学生/白领 | 浏览店铺、下单、查看订单状态、实时追踪骑手位置 |
| 商家 | SHOP | 餐饮店老板/员工 | 管理菜品、接单、查看营业数据 |
| 骑手 | RIDER | 配送员 | 接单、上报位置、查看配送任务 |
| 管理员 | ADMIN | 平台运营人员 | 管理用户/商家/骑手、查看派单记录、监控系统状态 |

### 1.4 架构设计要点

**单租户架构**：本项目是毕设项目，不涉及多租户隔离。

**微服务拆分依据**：
- 按业务域拆分（用户/商家/订单/调度），不按数据表拆分
- 每个服务独立数据库，不跨库 JOIN
- 派单调度是核心创新点，独立为 mall-dispatch 服务

---

## 2. 技术架构

### 2.1 技术栈

| 层级 | 技术 | 版本 | 说明 |
|---|---|---|---|
| **后端框架** | Spring Boot | 3.2.5 | 主框架 |
| **微服务** | Spring Cloud | 2023.0.2 | 微服务套件 |
| **微服务（阿里）** | Spring Cloud Alibaba | 2023.0.1.2 | Nacos/Sentinel |
| **注册/配置中心** | Nacos | 2.3.2 | Windows standalone 模式 |
| **网关** | Spring Cloud Gateway | 随 SC | 路由/JWT 鉴权 |
| **服务调用** | OpenFeign | 随 SC | 声明式调用 |
| **限流熔断** | Sentinel | 1.8.x | 故障注入实验 |
| **持久层** | MyBatis-Plus | 3.5.5 | spring-boot3-starter |
| **数据库** | MySQL | 8.0.40 | Windows 服务式安装 |
| **缓存** | Redis | 5.0.7 | WSL，GEO 命令用 GEORADIUS |
| **消息队列** | RabbitMQ | 3.8.3 | WSL，超时关单/异步解耦 |
| **鉴权** | JWT (jjwt) | 0.12.5 | 新 API，别抄旧教程 |
| **实时通信** | Spring WebSocket | 随 SB | 订单状态/骑手位置推送 |
| **前端框架** | Vue 3 | 3.4 | 组合式 API |
| **前端构建** | Vite | 5.x | 快速构建 |
| **前端 UI（移动端）** | Vant 4 | 4.x | 用户端/骑手端 |
| **前端 UI（管理端）** | Element Plus | 2.x | 管理端 |
| **状态管理** | Pinia | 2.x | 替代 Vuex |
| **路由** | Vue Router | 4.x | |
| **压测工具** | JMeter | 5.6 | 性能测试 |
| **接口文档** | Knife4j | 4.x | OpenAPI3 |

### 2.2 技术选型理由

**为什么选 Spring Cloud Alibaba 而不是 Netflix？**
- Netflix 系（Eureka/Hystrix）已停更，答辩会被问
- Alibaba 系是国产化适配，答辩加分

**为什么选 RabbitMQ 而不是 RocketMQ/Kafka？**
- RabbitMQ：路由灵活、延迟低、上手快，适合任务分发
- RocketMQ：事务消息是招牌，但运维成本高（NameServer+Broker 两进程）
- Kafka：吞吐王者，但无原生延迟消息，不适合外卖场景

**为什么 Redis 5.0.7 够用？**
- GEO 命令族（GEOADD/GEORADIUS）从 3.2 起就完整支持
- 代码锁定 `GEORADIUS`，不用 `GEOSEARCH`（6.2+ 才有）
- 毕设并发量 < 100 线程，5.0 vs 7.x 性能无差异

### 2.3 系统架构图

```
┌─────────────────────────────────────────────────────────────┐
│                      前端 H5（Vue3 + Vant4）                  │
│  ┌──────────┐  ┌──────────┐  ┌──────────┐                    │
│  │ 用户端   │  │ 骑手端   │  │ 管理端   │                    │
│  └────┬─────┘  └────┬─────┘  └────┬─────┘                    │
└───────┼──────────────┼──────────────┼────────────────────────┘
        │              │              │
        └──────────────┼──────────────┘
                       │ HTTP/WebSocket
                       ▼
              ┌────────────────┐
              │  mall-gateway  │  :8080（唯一对外端口）
              │  JWT 鉴权/路由  │
              └────────┬───────┘
                       │
        ┌──────────────┼──────────────┐
        ▼              ▼              ▼
  ┌──────────┐  ┌──────────┐  ┌──────────┐
  │mall-user │  │mall-shop │  │mall-order│
  │  :8081   │  │  :8082   │  │  :8083   │
  └──────────┘  └──────────┘  └────┬─────┘
                                   │ MQ
                                   ▼
                             ┌──────────┐
                             │mall-dispatch│
                             │  :8084      │
                             │ 派单引擎 A/B/C│
                             └─────────────┘

┌─────────────────────────────────────────────────────────────┐
│                         中间件层                              │
│  ┌──────────┐  ┌──────────┐  ┌──────────┐  ┌──────────┐    │
│  │  MySQL   │  │  Redis   │  │RabbitMQ  │  │  Nacos   │    │
│  │ Windows  │  │   WSL    │  │   WSL    │  │ Windows  │    │
│  │  8.0.40  │  │  5.0.7   │  │  3.8.3   │  │  2.3.2   │    │
│  └──────────┘  └──────────┘  └──────────┘  └──────────┘    │
└─────────────────────────────────────────────────────────────┘
```

### 2.4 服务依赖关系图

```
启动顺序：
1. MySQL/Redis/RabbitMQ/Nacos（中间件）
2. mall-gateway（网关，无依赖）
3. mall-user（用户服务，依赖 MySQL/Redis/Nacos）
4. mall-shop（商家服务，依赖 MySQL/Redis/Nacos）
5. mall-order（订单服务，依赖 MySQL/Redis/RabbitMQ/Nacos）
6. mall-dispatch（派单服务，依赖 MySQL/Redis/RabbitMQ/Nacos）

跨服务调用：
mall-order ──Feign──▶ mall-shop（查菜品价格）
mall-order ──MQ──▶ mall-dispatch（触发派单）
mall-dispatch ──MQ──▶ mall-order（派单结果回传）
mall-order ──MQ──▶ mall-shop（商家接单通知）
```

### 2.5 有状态/无状态组件标注

| 组件 | 状态 | 说明 | 水平扩展能力 |
|---|---|---|---|
| mall-gateway | 无状态 | JWT 校验、路由转发 | ✅ 可水平扩展 |
| mall-user | 无状态 | 用户 CRUD | ✅ 可水平扩展 |
| mall-shop | 无状态 | 商家 CRUD | ✅ 可水平扩展 |
| mall-order | 无状态 | 订单状态机 | ✅ 可水平扩展 |
| mall-dispatch | 无状态 | 派单引擎 | ✅ 可水平扩展 |
| MySQL | 有状态 | 数据持久化 | ❌ 需主从复制 |
| Redis | 有状态 | 缓存/GEO 索引 | ❌ 需集群模式 |
| RabbitMQ | 有状态 | 消息队列 | ❌ 需集群模式 |
| Nacos | 有状态 | 注册/配置中心 | ❌ 需集群模式 |

---

## 3. 权限体系

### 3.1 权限矩阵表

| 功能模块 | USER | SHOP | RIDER | ADMIN |
|---|---|---|---|---|
| 注册/登录 | ✅ | ✅ | ✅ | ✅ |
| 查看自己的信息 | ✅ | ✅ | ✅ | ✅ |
| 修改自己的信息 | ✅ | ✅ | ✅ | ✅ |
| 浏览店铺列表 | ✅ | ✅ | ✅ | ✅ |
| 查看店铺详情 | ✅ | ✅ | ✅ | ✅ |
| 管理自己的店铺 | - | ✅ | - | ✅ |
| 管理菜品（CRUD） | - | ✅ | - | ✅ |
| 下单 | ✅ | - | - | - |
| 查看自己的订单 | ✅ | - | - | - |
| 取消订单 | ✅ | - | - | - |
| 商家接单/拒单 | - | ✅ | - | ✅ |
| 骑手上线/下线 | - | - | ✅ | - |
| 骑手位置上报 | - | - | ✅ | - |
| 骑手接单/取餐/送达 | - | - | ✅ | - |
| 查看所有用户 | - | - | - | ✅ |
| 查看所有商家 | - | - | - | ✅ |
| 查看所有骑手 | - | - | - | ✅ |
| 查看所有订单 | - | - | - | ✅ |
| 查看派单记录 | - | - | - | ✅ |
| 手动触发派单 | - | - | - | ✅ |
| 切换派单策略 | - | - | - | ✅ |

### 3.2 数据过滤规则

```java
// 伪代码：数据过滤逻辑
public class DataFilterService {
    
    // 用户只能看到自己的订单
    public List<Order> getUserOrders(Long userId) {
        return orderMapper.selectList(
            new LambdaQueryWrapper<Order>()
                .eq(Order::getUserId, userId)
                .eq(Order::getDeleted, 0)
        );
    }
    
    // 商家只能看到自己店铺的订单
    public List<Order> getShopOrders(Long shopId) {
        return orderMapper.selectList(
            new LambdaQueryWrapper<Order>()
                .eq(Order::getShopId, shopId)
                .eq(Order::getDeleted, 0)
        );
    }
    
    // 骑手只能看到分配给自己的订单
    public List<Order> getRiderOrders(Long riderId) {
        return orderMapper.selectList(
            new LambdaQueryWrapper<Order>()
                .eq(Order::getRiderId, riderId)
                .eq(Order::getDeleted, 0)
        );
    }
    
    // 管理员可以看到所有数据
    public List<Order> getAllOrders() {
        return orderMapper.selectList(
            new LambdaQueryWrapper<Order>()
                .eq(Order::getDeleted, 0)
        );
    }
}
```

### 3.3 关键权限逻辑伪代码

```java
// Gateway JWT 过滤器
@Component
public class JwtAuthFilter implements GlobalFilter, Ordered {
    
    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        String path = exchange.getRequest().getURI().getPath();
        
        // 白名单放行
        if (isWhitelist(path)) {
            return chain.filter(exchange);
        }
        
        // 提取 Token
        String token = extractToken(exchange);
        if (token == null) {
            return unauthorized(exchange);
        }
        
        // 解析 JWT
        try {
            Claims claims = JwtUtil.parse(token, secretKey);
            Long userId = Long.parseLong(claims.getSubject());
            String role = claims.get("role", String.class);
            
            // 注入用户信息到 Header
            ServerHttpRequest request = exchange.getRequest().mutate()
                .header("X-User-Id", String.valueOf(userId))
                .header("X-User-Role", role)
                .build();
            
            return chain.filter(exchange.mutate().request(request).build());
        } catch (Exception e) {
            return unauthorized(exchange);
        }
    }
    
    @Override
    public int getOrder() {
        return -100;
    }
}
```

### 3.4 前端路由守卫规则

```javascript
// router/index.js
router.beforeEach((to, from, next) => {
  const token = localStorage.getItem('token');
  const role = localStorage.getItem('role');
  
  // 未登录跳登录页
  if (!token && to.meta.requiresAuth) {
    next('/login');
    return;
  }
  
  // 角色不匹配跳 403
  if (to.meta.roles && !to.meta.roles.includes(role)) {
    next('/403');
    return;
  }
  
  next();
});

// 路由配置示例
const routes = [
  {
    path: '/user/orders',
    component: UserOrders,
    meta: { requiresAuth: true, roles: ['USER'] }
  },
  {
    path: '/rider/tasks',
    component: RiderTasks,
    meta: { requiresAuth: true, roles: ['RIDER'] }
  },
  {
    path: '/admin/dispatch',
    component: AdminDispatch,
    meta: { requiresAuth: true, roles: ['ADMIN'] }
  }
];
```

### 3.5 敏感操作二次确认清单

| 操作 | 是否需要二次确认 | 确认方式 |
|---|---|---|
| 下单支付 | ✅ | 弹窗确认订单金额 |
| 取消订单 | ✅ | 弹窗确认取消原因 |
| 商家拒单 | ✅ | 弹窗确认拒单原因 |
| 骑手送达 | ❌ | 无需确认 |
| 管理员切换派单策略 | ✅ | 弹窗确认影响范围 |
| 删除菜品 | ✅ | 弹窗确认删除 |

---

## 4. 数据模型

### 4.1 ER 关系图

```
┌─────────────┐       ┌─────────────┐       ┌─────────────┐
│   t_user    │       │  t_address  │       │   t_shop    │
├─────────────┤       ├─────────────┤       ├─────────────┤
│ id          │◄──────│ user_id     │       │ id          │
│ username    │       │ lng, lat    │       │ name        │
│ password    │       │ detail      │       │ lng, lat    │
│ role        │       └─────────────┘       │ status      │
└─────────────┘                             └──────┬──────┘
                                                   │
                    ┌─────────────┐       ┌────────┴────────┐
                    │ t_category  │◄──────│     t_dish      │
                    ├─────────────┤       ├─────────────────┤
                    │ id          │       │ id              │
                    │ shop_id     │       │ shop_id         │
                    │ name        │       │ category_id     │
                    └─────────────┘       │ name, price     │
                                          └────────┬────────┘
                                                   │
                    ┌─────────────┐       ┌────────┴────────┐
                    │  t_order    │◄──────│  t_order_detail │
                    ├─────────────┤       ├─────────────────┤
                    │ id          │       │ id              │
                    │ order_no    │       │ order_id        │
                    │ user_id     │       │ dish_id         │
                    │ shop_id     │       │ num, unit_price │
                    │ rider_id    │       └─────────────────┘
                    │ status      │
                    │ address_lng │       ┌─────────────────┐
                    │ address_lat │       │t_order_status_log│
                    └──────┬──────┘       ├─────────────────┤
                           │              │ id              │
                           │              │ order_id        │
                           │              │ from_status     │
                           │              │ to_status       │
                           │              └─────────────────┘
                           │
                           │              ┌─────────────────┐
                           └─────────────▶│   t_rider       │
                                          ├─────────────────┤
                                          │ id              │
                                          │ name            │
                                          │ status          │
                                          │ current_lng     │
                                          │ current_lat     │
                                          │ capacity        │
                                          └────────┬────────┘
                                                   │
                                          ┌────────┴────────┐
                                          │t_dispatch_record│
                                          ├─────────────────┤
                                          │ id              │
                                          │ order_id        │
                                          │ batch_no        │
                                          │ strategy        │
                                          │ rider_id        │
                                          │ decision_time_ms│
                                          └─────────────────┘
```

### 4.2 完整 CREATE TABLE DDL

#### mall_user 库

```sql
-- 用户表
CREATE TABLE t_user (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
  username VARCHAR(32) NOT NULL UNIQUE COMMENT '用户名',
  password VARCHAR(100) NOT NULL COMMENT '密码（BCrypt加密）',
  nickname VARCHAR(32) COMMENT '昵称',
  phone VARCHAR(16) COMMENT '手机号',
  role VARCHAR(8) NOT NULL DEFAULT 'USER' COMMENT '角色：USER/ADMIN/RIDER',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除：0未删除/1已删除'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='用户表';

-- 收货地址表
CREATE TABLE t_address (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
  user_id BIGINT NOT NULL COMMENT '用户ID',
  receiver_name VARCHAR(32) NOT NULL COMMENT '收货人姓名',
  receiver_phone VARCHAR(16) NOT NULL COMMENT '收货人手机号',
  lng DOUBLE NOT NULL COMMENT '经度',
  lat DOUBLE NOT NULL COMMENT '纬度',
  detail VARCHAR(255) NOT NULL COMMENT '详细地址',
  is_default TINYINT NOT NULL DEFAULT 0 COMMENT '是否默认：0否/1是',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除：0未删除/1已删除',
  INDEX idx_user_id (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='收货地址表';
```

#### mall_shop 库

```sql
-- 商家表
CREATE TABLE t_shop (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
  name VARCHAR(64) NOT NULL COMMENT '商家名称',
  address VARCHAR(255) NOT NULL COMMENT '商家地址',
  lng DOUBLE NOT NULL COMMENT '商家经度（取货点）',
  lat DOUBLE NOT NULL COMMENT '商家纬度',
  phone VARCHAR(16) COMMENT '联系电话',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '营业状态：0打烊/1营业',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除：0未删除/1已删除'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='商家表';

-- 菜品分类表
CREATE TABLE t_category (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
  shop_id BIGINT NOT NULL COMMENT '商家ID',
  name VARCHAR(32) NOT NULL COMMENT '分类名称',
  sort INT NOT NULL DEFAULT 0 COMMENT '排序',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除：0未删除/1已删除',
  INDEX idx_shop_id (shop_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='菜品分类表';

-- 菜品表
CREATE TABLE t_dish (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
  shop_id BIGINT NOT NULL COMMENT '商家ID',
  category_id BIGINT NOT NULL COMMENT '分类ID',
  name VARCHAR(64) NOT NULL COMMENT '菜品名称',
  price DECIMAL(10,2) NOT NULL COMMENT '单价',
  image VARCHAR(255) COMMENT '图片URL',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '状态：0停售/1起售',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除：0未删除/1已删除',
  INDEX idx_shop_id (shop_id),
  INDEX idx_category_id (category_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='菜品表';
```

#### mall_order 库

```sql
-- 订单表（核心表，6 个时间戳字段为实验数据源）
CREATE TABLE t_order (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
  order_no VARCHAR(32) NOT NULL UNIQUE COMMENT '订单号（雪花算法生成）',
  user_id BIGINT NOT NULL COMMENT '用户ID',
  shop_id BIGINT NOT NULL COMMENT '商家ID',
  address_lng DOUBLE NOT NULL COMMENT '送达地址经度（快照）',
  address_lat DOUBLE NOT NULL COMMENT '送达地址纬度（快照）',
  status TINYINT NOT NULL DEFAULT 1 COMMENT '状态：1待支付/2待接单/3派单中/4待取餐/5配送中/6已完成/7已取消/8已退款',
  total DECIMAL(10,2) NOT NULL COMMENT '订单总额',
  pay_amount DECIMAL(10,2) NOT NULL COMMENT '实付金额',
  delivery_fee DECIMAL(10,2) NOT NULL DEFAULT 0.00 COMMENT '配送费',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '下单时间',
  pay_at DATETIME COMMENT '支付时间',
  accept_at DATETIME COMMENT '商家接单时间',
  assign_at DATETIME COMMENT '派单时间',
  pickup_at DATETIME COMMENT '骑手取餐时间',
  deliver_at DATETIME COMMENT '送达时间',
  cancel_at DATETIME COMMENT '取消时间',
  rider_id BIGINT COMMENT '骑手ID',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除：0未删除/1已删除',
  INDEX idx_user_id (user_id),
  INDEX idx_shop_id (shop_id),
  INDEX idx_rider_id (rider_id),
  INDEX idx_status (status),
  INDEX idx_created_at (created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单表';

-- 订单明细表
CREATE TABLE t_order_detail (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
  order_id BIGINT NOT NULL COMMENT '订单ID',
  dish_id BIGINT NOT NULL COMMENT '菜品ID',
  dish_name VARCHAR(64) NOT NULL COMMENT '菜品名称（快照）',
  num INT NOT NULL COMMENT '数量',
  unit_price DECIMAL(10,2) NOT NULL COMMENT '单价（快照）',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  INDEX idx_order_id (order_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单明细表';

-- 订单状态日志表（审计+答辩截图）
CREATE TABLE t_order_status_log (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
  order_id BIGINT NOT NULL COMMENT '订单ID',
  from_status TINYINT COMMENT '原状态',
  to_status TINYINT NOT NULL COMMENT '新状态',
  operator_type VARCHAR(16) NOT NULL COMMENT '操作者类型：USER/SHOP/RIDER/SYSTEM',
  operator_id BIGINT COMMENT '操作者ID',
  time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
  INDEX idx_order_id (order_id),
  INDEX idx_time (time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='订单状态日志表';

-- 模拟支付流水表
CREATE TABLE t_payment_mock (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
  order_no VARCHAR(32) NOT NULL COMMENT '订单号',
  trade_no VARCHAR(64) NOT NULL COMMENT '模拟交易号',
  pay_amount DECIMAL(10,2) NOT NULL COMMENT '支付金额',
  callback_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '回调时间',
  INDEX idx_order_no (order_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='模拟支付流水表';
```

#### mall_dispatch 库

```sql
-- 骑手表
CREATE TABLE t_rider (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
  name VARCHAR(32) NOT NULL COMMENT '骑手姓名',
  phone VARCHAR(16) NOT NULL COMMENT '手机号',
  status TINYINT NOT NULL DEFAULT 0 COMMENT '状态：0休息/1在线/2配送中',
  current_lng DOUBLE COMMENT '当前经度',
  current_lat DOUBLE COMMENT '当前纬度',
  capacity INT NOT NULL DEFAULT 3 COMMENT '同时持单上限',
  accept_count INT NOT NULL DEFAULT 0 COMMENT '历史接单数',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  deleted TINYINT NOT NULL DEFAULT 0 COMMENT '逻辑删除：0未删除/1已删除',
  INDEX idx_status (status)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='骑手表';

-- 派单记录表（实验数据核心表）
CREATE TABLE t_dispatch_record (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
  order_id BIGINT NOT NULL COMMENT '订单ID',
  batch_no VARCHAR(32) NOT NULL COMMENT '批次号',
  strategy VARCHAR(8) NOT NULL COMMENT '策略：A/B/C',
  rider_id BIGINT COMMENT '指派骑手ID',
  candidate_count INT NOT NULL COMMENT '候选骑手数',
  candidate_details JSON COMMENT '候选得分明细（JSON）',
  decision_time_ms INT NOT NULL COMMENT '决策耗时（毫秒）',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  INDEX idx_order_id (order_id),
  INDEX idx_batch_no (batch_no),
  INDEX idx_strategy (strategy),
  INDEX idx_create_time (create_time)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='派单记录表';

-- 批次统计表
CREATE TABLE t_batch_stat (
  id BIGINT AUTO_INCREMENT PRIMARY KEY COMMENT '主键',
  batch_no VARCHAR(32) NOT NULL COMMENT '批次号',
  strategy VARCHAR(8) NOT NULL COMMENT '策略：A/B/C',
  order_count INT NOT NULL COMMENT '订单数',
  rider_count INT NOT NULL COMMENT '骑手数',
  total_empty_distance DOUBLE COMMENT '总空驶距离（米）',
  dispatch_time_ms INT NOT NULL COMMENT '批次派单耗时（毫秒）',
  create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  INDEX idx_batch_no (batch_no),
  INDEX idx_strategy (strategy)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='批次统计表';
```

### 4.3 JSON 字段结构示例

```json
// t_dispatch_record.candidate_details 示例
{
  "candidates": [
    {
      "riderId": 1,
      "distance": 1200.5,
      "load": 1,
      "score": 0.85,
      "selected": true
    },
    {
      "riderId": 2,
      "distance": 1500.0,
      "load": 2,
      "score": 0.72,
      "selected": false
    }
  ]
}
```

### 4.4 索引清单

已在 DDL 中定义，关键索引：
- `t_order.idx_user_id`：用户查自己的订单
- `t_order.idx_shop_id`：商家查自己店铺的订单
- `t_order.idx_rider_id`：骑手查自己的订单
- `t_order.idx_status`：按状态筛选
- `t_order.idx_created_at`：按时间排序
- `t_dispatch_record.idx_batch_no`：按批次查询
- `t_dispatch_record.idx_strategy`：按策略分组统计

### 4.5 数据库迁移策略

**本项目不使用迁移工具**，原因：
- 毕设项目，数据库结构在开发初期确定
- 使用 SQL 脚本手动管理
- 建表脚本放在 `sql/` 目录，按库分文件

### 4.6 大表迁移注意事项

不适用（毕设项目数据量小）。

### 4.7 数据增长预估与归档策略

| 表 | 预估月增长 | 归档策略 |
|---|---|---|
| t_order | 1000 行 | 不归档（数据量小） |
| t_order_status_log | 5000 行 | 不归档 |
| t_dispatch_record | 1000 行 | 不归档 |

---

## 5. 功能模块详细说明

### 5.1 用户模块（mall-user）

**功能描述：**
- 用户注册/登录
- 查看/修改个人信息
- 收货地址管理

**业务规则：**
- 用户名唯一，3-32 字符
- 密码 BCrypt 加密，至少 6 位
- 手机号可选，11 位数字
- 收货地址经纬度必填

**用户交互流程（正常路径）：**
1. 用户打开注册页 → 填写用户名/密码/手机号 → 点击注册 → 成功跳登录页
2. 用户登录 → 输入用户名/密码 → 成功返回 JWT → 前端存 localStorage → 跳首页
3. 用户添加地址 → 填写收货人/电话/经纬度/详细地址 → 保存成功

**异常处理：**
- 用户名已存在：返回 400，提示"用户名已存在"
- 密码错误：返回 401，提示"用户名或密码错误"
- Token 过期：返回 401，前端跳登录页

**数据流向：**
```
前端 POST /api/user/register
  → mall-user UserController.register()
    → UserService.register()
      → UserMapper.insert()
  → 返回 {code: 200, msg: "注册成功"}
```

**幂等性设计：**
- 注册接口：用户名唯一约束防重复
- 登录接口：无状态，无需幂等

**并发控制：**
- 无并发写入场景

### 5.2 商家模块（mall-shop）

**功能描述：**
- 商家信息管理
- 菜品分类管理
- 菜品 CRUD
- 营业状态切换

**业务规则：**
- 商家名称 2-64 字符
- 菜品价格 DECIMAL(10,2)，≥ 0.01
- 菜品图片可选，本地存储
- 营业状态切换实时生效

**用户交互流程（正常路径）：**
1. 商家登录 → 进入管理页 → 查看菜品列表
2. 商家添加菜品 → 填写名称/价格/分类 → 上传图片 → 保存成功
3. 商家切换营业状态 → 点击"营业中/已打烊" → 状态更新

**异常处理：**
- 菜品价格 ≤ 0：返回 400，提示"价格必须大于 0"
- 图片上传失败：返回 500，提示"图片上传失败"

**数据流向：**
```
前端 POST /api/shop/dish
  → mall-shop DishController.create()
    → DishService.create()
      → DishMapper.insert()
      → Redis 删除缓存 dish:list:{shopId}
  → 返回 {code: 200, data: dish}
```

**幂等性设计：**
- 菜品创建：无幂等需求（允许重复创建）

**并发控制：**
- 菜品更新：乐观锁（version 字段，本期不实现）

### 5.3 订单模块（mall-order）

**功能描述：**
- 下单
- 模拟支付
- 查看订单列表/详情
- 取消订单
- 超时关单（MQ 消费者）

**业务规则：**
- 下单时服务端重算金额（不信前端价）
- 下单时快照地址经纬度
- 支付后状态从 1→2
- 商家接单后状态从 2→3
- 派单后状态从 3→4
- 骑手取餐后状态从 4→5
- 骑手送达后状态从 5→6
- 超时 15 分钟未支付自动关单（MQ 延迟队列）

**订单状态机：**
```
1 待支付 → 2 待接单 → 3 派单中 → 4 待取餐 → 5 配送中 → 6 已完成
   │            │           │
   └→ 7 已取消  └→ 8 已退款  └→ 重新派单
```

**用户交互流程（正常路径）：**
1. 用户选菜品 → 加入购物车 → 确认订单 → 下单 → 状态 1
2. 用户模拟支付 → 状态 2 → 商家接单 → 状态 3
3. 系统自动派单 → 状态 4 → 骑手接单 → 状态 5
4. 骑手取餐 → 状态 5 → 骑手送达 → 状态 6

**异常处理：**
- 下单时菜品已停售：返回 400，提示"菜品已停售"
- 支付超时：MQ 消费者自动关单，状态 7
- 重复支付：幂等校验，只处理一次

**数据流向：**
```
前端 POST /api/order
  → mall-order OrderController.create()
    → OrderService.create()
      → 重算金额
      → OrderMapper.insert()
      → OrderDetailMapper.batchInsert()
      → 发 MQ 消息 order.created
  → 返回 {code: 200, data: orderNo}
```

**幂等性设计：**
- 下单接口：前端传幂等键（orderNo），服务端校验
- 支付接口：订单状态校验，只有状态 1 才处理

**并发控制：**
- 下单时扣库存：乐观锁（本期不实现，数据量小）

### 5.4 派单模块（mall-dispatch）

**功能描述：**
- 骑手管理（上线/下线/位置上报）
- 派单引擎（策略 A/B/C）
- 派单记录查询
- 手动触发派单

**业务规则：**
- 骑手上线后同步写 Redis GEO 索引
- 每 5 秒扫一次"派单中"订单，成批调用策略
- 策略通过 Nacos 配置动态切换
- 派单记录落库（实验数据源）

**派单策略：**
- **策略 A（贪心）**：找最近的空闲骑手
- **策略 B（Redis GEO）**：用 GEORADIUS 查 3km 内骑手，再贪心
- **策略 C（匈牙利算法）**：建代价矩阵，O(n³) 求全局最优

**用户交互流程（正常路径）：**
1. 骑手登录 → 点击"上线" → 位置上报 → Redis GEO 更新
2. 用户下单 → 商家接单 → 订单状态 3
3. 系统每 5 秒扫一次 → 调用策略 → 指派骑手 → 订单状态 4
4. 骑手接单 → 取餐 → 送达 → 订单状态 6

**异常处理：**
- 无骑手可派：记录日志，下一批次重试
- 策略执行超时：降级为策略 A

**数据流向：**
```
MQ 消费 order.created
  → mall-dispatch DispatchConsumer.handle()
    → 加入待派队列
    → 每 5 秒 BatchDispatcher.run()
      → 加载待派订单 + 可用骑手
      → 调用策略 A/B/C
      → 发 MQ 消息 rider.assigned
      → 写 t_dispatch_record
```

**幂等性设计：**
- 派单接口：订单状态校验，只有状态 3 才处理

**并发控制：**
- 批次锁：Redis SETNX 防多实例重复消费

---

## 6. AI Prompt 设计

**本项目不涉及 AI 服务。**

---

## 7. 页面清单与路由

### 7.1 按角色分组的页面表

| 角色 | 页面名 | 路由 | 说明 |
|---|---|---|---|
| USER | 登录 | /login | 用户登录 |
| USER | 注册 | /register | 用户注册 |
| USER | 首页（店铺列表） | /user/shops | 浏览店铺 |
| USER | 店铺详情 | /user/shop/:id | 查看菜品 |
| USER | 购物车 | /user/cart | 购物车 |
| USER | 确认订单 | /user/checkout | 确认下单 |
| USER | 我的订单 | /user/orders | 订单列表 |
| USER | 订单详情 | /user/order/:no | 订单详情+骑手位置 |
| USER | 我的地址 | /user/addresses | 地址管理 |
| SHOP | 商家登录 | /shop/login | 商家登录 |
| SHOP | 菜品管理 | /shop/dishes | 菜品 CRUD |
| SHOP | 订单管理 | /shop/orders | 商家接单 |
| RIDER | 骑手登录 | /rider/login | 骑手登录 |
| RIDER | 接单大厅 | /rider/tasks | 在线/离线切换 |
| RIDER | 任务详情 | /rider/task/:no | 接单/取餐/送达 |
| ADMIN | 管理员登录 | /admin/login | 管理员登录 |
| ADMIN | 用户管理 | /admin/users | 查看所有用户 |
| ADMIN | 商家管理 | /admin/shops | 查看所有商家 |
| ADMIN | 骑手管理 | /admin/riders | 查看所有骑手 |
| ADMIN | 订单监控 | /admin/orders | 查看所有订单 |
| ADMIN | 派单记录 | /admin/dispatch | 查看派单记录+切换策略 |

### 7.2 列表页规范

- **排序**：默认按创建时间倒序
- **分页**：默认 page_size=10，可选 10/20/50
- **搜索**：支持按名称/订单号搜索
- **筛选**：支持按状态筛选

### 7.3 核心用户流程图

**用户下单流程：**
```
首页 → 选店铺 → 选菜品 → 加购物车 → 确认订单 → 支付 → 等待配送 → 查看骑手位置 → 送达
```

**骑手配送流程：**
```
登录 → 上线 → 接单 → 到店取餐 → 配送 → 送达 → 下线
```

### 7.4 前端路由守卫逻辑

```javascript
// 未登录跳登录页
if (!token && to.meta.requiresAuth) {
  next('/login');
}

// 角色不匹配跳 403
if (to.meta.roles && !to.meta.roles.includes(role)) {
  next('/403');
}
```

### 7.5 前端弱网/离线兜底方案

- **长表单暂存**：localStorage 暂存，提交成功后清除
- **提交失败重试**：弹窗提示"网络异常，是否重试？"
- **断网提示**：顶部 banner 提示"网络已断开"

---

## 8. API 接口清单

### 8.1 mall-user API

| 方法 | 路径 | 说明 | 角色 |
|---|---|---|---|
| POST | /api/user/register | 注册 | 匿名 |
| POST | /api/user/login | 登录 | 匿名 |
| GET | /api/user/me | 当前用户信息 | USER/SHOP/RIDER/ADMIN |
| PUT | /api/user/me | 修改个人信息 | USER/SHOP/RIDER/ADMIN |
| POST | /api/user/address | 添加地址 | USER |
| GET | /api/user/address | 地址列表 | USER |
| PUT | /api/user/address/:id | 修改地址 | USER |
| DELETE | /api/user/address/:id | 删除地址 | USER |

**API 总数：8**

### 8.2 mall-shop API

| 方法 | 路径 | 说明 | 角色 |
|---|---|---|---|
| GET | /api/shop/list | 店铺列表 | 所有角色 |
| GET | /api/shop/:id | 店铺详情 | 所有角色 |
| GET | /api/shop/:id/dishes | 菜品列表 | 所有角色 |
| POST | /api/shop/dish | 添加菜品 | SHOP/ADMIN |
| PUT | /api/shop/dish/:id | 修改菜品 | SHOP/ADMIN |
| DELETE | /api/shop/dish/:id | 删除菜品 | SHOP/ADMIN |
| PUT | /api/shop/:id/status | 切换营业状态 | SHOP/ADMIN |
| PUT | /api/shop/order/:orderNo/accept | 商家接单 | SHOP |
| PUT | /api/shop/order/:orderNo/reject | 商家拒单 | SHOP |

**API 总数：9**

### 8.3 mall-order API

| 方法 | 路径 | 说明 | 角色 |
|---|---|---|---|
| POST | /api/order | 下单 | USER |
| PUT | /api/order/:orderNo/pay | 模拟支付 | USER |
| GET | /api/order/list | 我的订单 | USER |
| GET | /api/order/:orderNo | 订单详情 | USER/SHOP/RIDER/ADMIN |
| PUT | /api/order/:orderNo/cancel | 取消订单 | USER |
| WS | /ws/order | 订单状态推送 | USER |

**API 总数：6**

### 8.4 mall-dispatch API

| 方法 | 路径 | 说明 | 角色 |
|---|---|---|---|
| POST | /api/dispatch/rider/login | 骑手登录 | 匿名 |
### 8.4 mall-dispatch API

| 方法 | 路径 | 说明 | 角色 |
|---|---|---|---|
| POST | /api/dispatch/rider/login | 骑手登录 | 匿名 |
| PUT | /api/dispatch/rider/online | 骑手上线 | RIDER |
| PUT | /api/dispatch/rider/offline | 骑手下线 | RIDER |
| POST | /api/dispatch/rider/location | 位置上报 | RIDER |
| PUT | /api/dispatch/rider/order/{orderNo}/accept | 骑手接单 | RIDER |
| PUT | /api/dispatch/rider/order/{orderNo}/picked | 骑手取餐 | RIDER |
| PUT | /api/dispatch/rider/order/{orderNo}/delivered | 骑手送达 | RIDER |
| GET | /api/dispatch/admin/records | 派单记录查询 | ADMIN |
| POST | /api/dispatch/admin/trigger | 手动触发派单 | ADMIN |

**API 总数：9**

### 8.5 API 总计

| 模块 | API 数量 |
|---|---|
| mall-user | 8 |
| mall-shop | 9 |
| mall-order | 6 |
| mall-dispatch | 9 |
| **总计** | **32** |

### 8.6 关键 API 请求/响应示例

#### 登录接口

**请求：**
```http
POST /api/user/login
Content-Type: application/json

{
  "username": "demo",
  "password": "123456"
}
```

**响应：**
```json
{
  "code": 200,
  "msg": "success",
  "data": {
    "token": "eyJhbGciOiJIUzI1NiJ9...",
    "nickname": "张三",
    "role": "USER"
  }
}
```

#### 下单接口

**请求：**
```http
POST /api/order
Authorization: Bearer eyJhbGciOiJIUzI1NiJ9...
Content-Type: application/json

{
  "shopId": 1,
  "addressId": 1,
  "items": [
    {"dishId": 101, "num": 2},
    {"dishId": 102, "num": 1}
  ],
  "idempotentKey": "order_20261018_001"
}
```

**响应：**
```json
{
  "code": 200,
  "msg": "success",
  "data": {
    "orderNo": "202610181234567890"
  }
}
```

---

## 9. 高并发/性能方案

### 9.1 峰值流量估算

**公式：** 峰值 QPS = 日活用户 × 每用户日均操作次数 / 86400 × 峰值系数

**假设：**
- 日活用户：100（毕设演示规模）
- 每用户日均操作：10 次（浏览+下单+查看）
- 峰值系数：3（午高峰集中下单）

**计算：**
```
峰值 QPS = 100 × 10 / 86400 × 3 ≈ 0.035 QPS
```

**结论：** 峰值流量极低，无需特殊优化。

### 9.2 并发承载分析表

| 操作 | 同时人数 | 处理方式 | 响应时间 | 结论 |
|---|---|---|---|---|
| 浏览店铺 | 10 | 缓存 + 数据库 | < 100ms | ✅ 无压力 |
| 下单 | 5 | 数据库事务 | < 200ms | ✅ 无压力 |
| 派单 | 5 | 内存计算 | < 50ms | ✅ 无压力 |
| 位置上报 | 20 | Redis GEO | < 50ms | ✅ 无压力 |

### 9.3 缓存策略

| 数据 | 缓存类型 | TTL | 失效策略 |
|---|---|---|---|
| 店铺营业状态 | String | 10min | 更新时主动删除 |
| 菜品列表 | String(JSON) | 5min | 更新时主动删除 |
| 用户 Token | String | 12h | 自然过期 |

### 9.4 缓存防护策略

- **穿透**：缓存空值（TTL 5min）
- **击穿**：互斥锁（Redis SETNX）
- **雪崩**：TTL 加随机偏移（±10%）

### 9.5 异步队列配置

| 队列 | Worker 数量 | 并发数 | 超时 | 重试 |
|---|---|---|---|---|
| 派单队列 | 1 | 1 | 5s | 3 次 |
| 超时关单队列 | 1 | 1 | 5s | 3 次 |

### 9.6 数据库连接池配置

```yaml
spring:
  datasource:
    hikari:
      minimum-idle: 5
      maximum-pool-size: 20
      idle-timeout: 300000
      max-lifetime: 1800000
      connection-timeout: 30000
```

### 9.7 限流规则

- **全局**：100 QPS（Sentinel 配置）
- **单用户**：10 QPS
- **单 IP**：20 QPS

### 9.8 乐观锁/悲观锁使用场景

- **乐观锁**：本期不实现（数据量小）
- **悲观锁**：本期不实现（无高并发场景）

### 9.9 幂等性设计方案

| 接口 | 幂等机制 |
|---|---|
| 下单 | 前端传 idempotentKey，服务端校验 |
| 支付 | 订单状态校验（只有状态 1 才处理） |
| 派单 | 订单状态校验（只有状态 3 才处理） |

---

## 10. 安全设计方案

### 10.1 五层防护

| 层级 | 措施 |
|---|---|
| **网络层** | HTTPS（本期不实现，HTTP 即可） |
| **应用层** | JWT 鉴权、RBAC 权限、SQL 注入防护（MyBatis-Plus 参数化） |
| **数据层** | 密码 BCrypt 加密、逻辑删除 |
| **运维层** | 日志审计、敏感信息脱敏 |
| **密钥层** | JWT Secret 放配置文件，不入代码库 |

### 10.2 具体措施

- **JWT 鉴权**：Gateway 全局过滤器，白名单放行登录接口
- **RBAC 权限**：4 角色（USER/SHOP/RIDER/ADMIN），数据过滤
- **SQL 注入**：MyBatis-Plus 参数化查询，禁止拼接 SQL
- **XSS**：前端输入过滤，后端不存储用户输入的 HTML
- **CSRF**：前后端分离，Token 鉴权，无需 CSRF Token

### 10.3 API 错误码定义

| 错误码 | 说明 |
|---|---|
| 200 | 成功 |
| 400 | 参数错误 |
| 401 | 未登录/Token 过期 |
| 403 | 无权限 |
| 404 | 资源不存在 |
| 500 | 服务器内部错误 |

### 10.4 日志设计规范

- **格式**：JSON 结构化日志
- **级别**：DEBUG/INFO/WARN/ERROR
- **脱敏**：密码、Token 不记录
- **链路追踪**：本期不实现（数据量小）

### 10.5 敏感数据加密

- **密码**：BCrypt 加密，强度 10
- **手机号**：明文存储（毕设项目，无需加密）

---

## 11. 移动端适配策略

### 11.1 断点定义

- **移动端**：< 768px
- **平板**：768px - 1024px
- **桌面**：> 1024px

### 11.2 关键页面布局差异

| 页面 | PC 布局 | 移动端布局 |
|---|---|---|
| 店铺列表 | 3 列网格 | 1 列列表 |
| 菜品详情 | 左右分栏 | 上下堆叠 |
| 订单跟踪 | 地图 + 详情 | 地图全屏 |

### 11.3 浏览器兼容

- **最低支持**：Chrome 90+、Safari 14+、Firefox 88+
- **不支持**：IE

---

## 12. 开发规约与已知陷阱

### 12.1 类型统一规约

- **时间类型**：所有时间字段统一用 `DATETIME`，代码中统一用 `LocalDateTime`
- **主键类型**：所有表统一用 `BIGINT AUTO_INCREMENT`
- **空值语义**：数据库 NULL = Java null = JSON null
- **枚举值**：角色/状态统一大写（USER/SHOP/RIDER/ADMIN）

### 12.2 框架组合兼容性验证

**已知陷阱：**
- Spring Boot 3.2.5 必须用 `mybatis-plus-spring-boot3-starter`（老 artifact 不生效）
- jjwt 0.12.5 新 API（`Jwts.parser().verifyWith()`），别抄 0.9 旧教程
- Spring Cloud Gateway 不能引 `spring-boot-starter-web`（与 Netty 冲突）

**开发第一天必须先跑：**
```bash
mvn clean package -DskipTests
```
期望：BUILD SUCCESS，7 个模块全绿。

### 12.3 外键依赖与数据操作顺序

**表的拓扑排序（按 FK 依赖）：**
```
t_user → t_address
t_shop → t_category → t_dish
t_user + t_shop → t_order → t_order_detail
t_order → t_order_status_log
t_rider → t_dispatch_record
```

**种子数据插入顺序：**
1. t_user（管理员、测试用户）
2. t_shop（测试商家）
3. t_category + t_dish（测试菜品）
4. t_rider（测试骑手）

**测试数据清理顺序（按依赖逆序）：**
1. t_dispatch_record
2. t_order_status_log
3. t_order_detail
4. t_order
5. t_dish
6. t_category
7. t_shop
8. t_address
9. t_user
10. t_rider

### 12.4 全局副作用清单与测试隔离

**全局副作用组件：**
- Redis 缓存（测试后清理）
- RabbitMQ 消息（测试后清理）
- 数据库数据（测试后回滚）

**测试隔离策略：**
- 使用独立测试数据库（mall_test）
- 使用独立 Redis db（db=1）
- 每个测试用例后清理数据

### 12.5 本地与生产环境差异

| 维度 | 本地开发 | 生产环境 | 常见踩坑 |
|---|---|---|---|
| 数据库版本 | MySQL 8.0.40 | MySQL 8.0.40 | 无差异 |
| Java 版本 | JDK 21 | JDK 21 | 无差异 |
| 操作系统 | Windows 11 | Linux | 文件路径大小写 |
| 时区 | Asia/Shanghai | Asia/Shanghai | 无差异 |
| 数据量 | 几十条 | 几千条 | 慢查询 |

### 12.6 数据库连接与 ORM 注意事项

- **连接池**：HikariCP，pool_size=20
- **事务边界**：下单、支付、派单需要在同一事务内
- **Migration**：手动 SQL 脚本，无自动迁移

---

## 13. 测试策略

### 13.1 测试基础设施验证

**开发第一天必须完成：**
```bash
# 启动所有服务
mvn spring-boot:run -pl mall-user

# 测试登录接口
curl -X POST http://localhost:8081/register -H "Content-Type: application/json" -d '{"username":"test","password":"123456"}'
```
期望：返回 200，数据库有 test 用户。

### 13.2 测试数据管理

- **测试数据库**：mall_test（独立）
- **测试 Redis**：db=1（独立）
- **数据清理**：每个测试用例后 DELETE

### 13.3 后端测试用例

| 模块 | 测试场景 |
|---|---|
| 用户模块 | 注册成功/失败、登录成功/失败、权限校验 |
| 商家模块 | 菜品 CRUD、营业状态切换 |
| 订单模块 | 下单、支付、取消、超时关单 |
| 派单模块 | 策略 A/B/C、无骑手可派 |

### 13.4 前端测试

- **关键页面**：登录、下单、订单跟踪
- **验收标准**：功能正常、无 JS 错误、响应时间 < 2s

### 13.5 压力测试

- **工具**：JMeter 5.6
- **场景**：下单链路 500 并发
- **通过标准**：响应时间 < 500ms，错误率 < 1%

---

## 14. CI/CD 与部署方案

### 14.1 仓库结构

**Monorepo**：所有服务在一个仓库
```
mall/
├── mall-parent/
├── mall-common/
├── mall-gateway/
├── mall-user/
├── mall-shop/
├── mall-order/
├── mall-dispatch/
├── mall-sim/
├── mall-h5/
└── sql/
```

### 14.2 Docker Compose 配置

**本期不实现 Docker 部署**，原因：
- 毕设项目，本地开发即可
- 中间件已在 WSL 运行，无需容器化

### 14.3 自动部署流程

**本期不实现自动部署**，手动部署步骤：
1. 启动中间件（MySQL/Redis/RabbitMQ/Nacos）
2. 启动 5 个微服务（IDEA 或命令行）
3. 启动前端（npm run dev）

### 14.4 本地开发环境搭建

```bash
# 1. 启动中间件
# Windows: MySQL、Nacos
# WSL: Redis、RabbitMQ

# 2. 启动后端
cd mall
mvn clean package -DskipTests
java -jar mall-gateway/target/mall-gateway-0.0.1-SNAPSHOT.jar
# ... 启动其他服务

# 3. 启动前端
cd mall-h5
npm install
npm run dev
```

### 14.5 多环境管理

| 环境 | 数据库 | Redis | Nacos |
|---|---|---|---|
| Dev | mall_dev | db=0 | localhost:8848 |
| Test | mall_test | db=1 | localhost:8848 |
| Prod | mall_prod | db=2 | localhost:8848 |

---

## 15. 架构韧性设计

### 15.1 单点故障识别

| 组件 | 是否单点 | V2 消除方案 |
|---|---|---|
| mall-gateway | ✅ 是 | 多实例 + 负载均衡 |
| mall-user | ✅ 是 | 多实例 |
| mall-shop | ✅ 是 | 多实例 |
| mall-order | ✅ 是 | 多实例 |
| mall-dispatch | ✅ 是 | 多实例 |
| MySQL | ✅ 是 | 主从复制 |
| Redis | ✅ 是 | 集群模式 |
| RabbitMQ | ✅ 是 | 集群模式 |
| Nacos | ✅ 是 | 集群模式 |

### 15.2 故障影响矩阵

| 组件故障 | 影响功能 |
|---|---|
| mall-gateway 故障 | 所有功能不可用 |
| mall-user 故障 | 登录、注册不可用 |
| mall-shop 故障 | 店铺浏览、菜品管理不可用 |
| mall-order 故障 | 下单、支付不可用 |
| mall-dispatch 故障 | 派单不可用，订单卡在状态 3 |
| MySQL 故障 | 所有功能不可用 |
| Redis 故障 | 缓存失效、GEO 索引失效 |
| RabbitMQ 故障 | 异步消息丢失 |
| Nacos 故障 | 服务注册失效，但已注册服务可继续运行 |

### 15.3 RTO/RPO 定义

- **RTO（恢复时间目标）**：30 分钟
- **RPO（恢复点目标）**：5 分钟（MQ 消息可能丢失）

### 15.4 熔断器设计

**Sentinel 配置：**
- 超时阈值：3s
- 熔断比例：50%
- 熔断时长：10s

### 15.5 自动恢复机制

- **进程重启**：systemd 自动重启（本期不实现）
- **连接重连**：HikariCP 自动重连
- **磁盘告警**：本期不实现

### 15.6 优雅降级层级

| 层级 | 状态 | 说明 |
|---|---|---|
| L0 | 正常 | 所有功能可用 |
| L1 | 部分降级 | 缓存失效，响应变慢 |
| L2 | 核心降级 | 派单不可用，订单卡在状态 3 |
| L3 | 紧急降级 | 只有浏览功能可用 |
| L4 | 完全不可用 | 所有功能不可用 |

### 15.7 超时分级策略

| 操作类型 | 超时阈值 | 用户体验 |
|---|---|---|
| 浏览 | 3s | 提示"加载失败，请重试" |
| 下单 | 5s | 提示"下单失败，请重试" |
| 支付 | 10s | 提示"支付超时，请重试" |
| 派单 | 5s | 自动重试 |

### 15.8 默认值/Fallback 清单

| 外部依赖 | Fallback |
|---|---|
| Redis 不可用 | 降级为数据库查询 |
| RabbitMQ 不可用 | 同步调用（本期不实现） |
| Nacos 不可用 | 使用本地配置 |

---

## 16. 跨系统状态一致性

### 16.1 订单状态机

```
1 待支付 → 2 待接单 → 3 派单中 → 4 待取餐 → 5 配送中 → 6 已完成
   │            │           │
   └→ 7 已取消  └→ 8 已退款  └→ 重新派单
```

### 16.2 三层保障机制

- **回调确认**：MQ 消费者手动 ack
- **主动查询**：定时任务检查异常订单
- **定时对账**：本期不实现

### 16.3 不一致处理

- **人工审核队列**：t_order_status_log 查询异常订单
- **对账告警**：本期不实现

---

## 17. 第三方服务风险管理

### 17.1 第三方服务清单

**本项目不使用第三方服务**（模拟支付、本地存储）。

### 17.2 冷启动预热计划

不适用。

### 17.3 费用预警机制

不适用。

### 17.4 备选方案

不适用。

---

## 18. 事故响应流程

### 18.1 事故分级标准

| 级别 | 定义 | 响应时间 |
|---|---|---|
| P0 | 所有功能不可用 | 5 分钟 |
| P1 | 核心功能不可用（下单/派单） | 15 分钟 |
| P2 | 非核心功能不可用（浏览） | 30 分钟 |
| P3 | 性能下降 | 1 小时 |

### 18.2 响应时间承诺

- **P0**：5 分钟响应，30 分钟恢复
- **P1**：15 分钟响应，1 小时恢复
- **P2**：30 分钟响应，2 小时恢复
- **P3**：1 小时响应，4 小时恢复

### 18.3 升级路径

```
开发者（你） → 导师 → 答辩委员会
```

### 18.4 人工应急预案

- **系统不可用**：手动记录订单，事后补录
- **数据丢失**：从备份恢复

### 18.5 用户沟通预案

- **公告模板**："系统维护中，预计 X 分钟恢复"
- **通知渠道**：微信群

### 18.6 事后复盘模板

```markdown
# 事故复盘

## 事故概述
- 时间：
- 影响范围：
- 持续时间：

## 根因分析
- 

## 改进措施
- 

## 经验教训
- 
```

---

## 19. 开发里程碑

### 19.1 按周划分计划

| 周 | 日期 | 核心任务 | 交付物 | 工时 |
|---|---|---|---|---|
| **W1** | 10/18-19 | 环境搭建 + 骨架 | 5 服务注册成功、网关打通 | 10h |
| **W2** | 10/25-26 | shop+order 服务 | 店铺 CRUD + 下单链路 | 10h |
| **W3** | 11/1-2 | 派单引擎 A/B | 自动派单可用 | 10h |
| **W4** | 11/8-9 | 策略 C + 仿真器 | KM 算法 + 仿真 CSV | 10h |
| **W5** | 11/15-16 | 前端 H5 | 三端可用 | 10h |
| **W6** | 11/22-23 | 实验数据 | 三策略对比 CSV | 10h |
| **W7** | 11/29-30 | 缓冲加固 | 修 bug + 功能冻结 | 10h |
| **W8** | 12/6-7 | 论文启动 | 第 1-3 章初稿 | 10h |

### 19.2 每周交付物

- **W1**：环境全通、gateway+user 登录可用
- **W2**：完整业务链路（下单→支付→商家接单）
- **W3**：自动派单可用
- **W4**：三策略对比数据
- **W5**：前端 H5 可用
- **W6**：实验数据齐全
- **W7**：功能冻结
- **W8**：论文第 1-3 章

### 19.3 推荐的开发模式

**单 Agent 模式**：你自己开发，我提供代码生成和问题排查支持。

---

## 20. 环境变量与配置

### 20.1 完整 .env 模板

```bash
# MySQL
MYSQL_HOST=localhost
MYSQL_PORT=3306
MYSQL_USERNAME=mall
MYSQL_PASSWORD=<MySQL密码>

# Redis
REDIS_HOST=localhost
REDIS_PORT=6379
REDIS_PASSWORD=<Redis密码>

# RabbitMQ
RABBITMQ_HOST=localhost
RABBITMQ_PORT=5672
RABBITMQ_USERNAME=mall
RABBITMQ_PASSWORD=<MQ密码>

# Nacos
NACOS_SERVER_ADDR=localhost:8848
NACOS_NAMESPACE=<命名空间ID>

# JWT
JWT_SECRET=<至少32字符随机串>
JWT_TTL_MINUTES=720

# 派单策略
DISPATCH_STRATEGY=B
```

### 20.2 .env.example

```bash
# MySQL
MYSQL_HOST=localhost
MYSQL_PORT=3306
MYSQL_USERNAME=mall
MYSQL_PASSWORD=your_mysql_password

# Redis
REDIS_HOST=localhost
REDIS_PORT=6379
REDIS_PASSWORD=your_redis_password

# RabbitMQ
RABBITMQ_HOST=localhost
RABBITMQ_PORT=5672
RABBITMQ_USERNAME=mall
RABBITMQ_PASSWORD=your_rabbitmq_password

# Nacos
NACOS_SERVER_ADDR=localhost:8848
NACOS_NAMESPACE=your_namespace_id

# JWT
JWT_SECRET=your_jwt_secret_at_least_32_chars
JWT_TTL_MINUTES=720

# 派单策略
DISPATCH_STRATEGY=B
```

### 20.3 .gitignore

```
.env
target/
.idea/
*.iml
node_modules/
secrets.local.txt
```

### 20.4 运行时可调配置

| 配置项 | 说明 | 是否需要重启 |
|---|---|---|
| dispatch.strategy | 派单策略 A/B/C | ❌ 不需要（Nacos 动态配置） |
| dispatch.weights.* | 代价函数权重 | ❌ 不需要 |
| jwt.ttl-minutes | Token 有效期 | ✅ 需要 |

### 20.5 特性开关

**本期不实现特性开关**。

---

## 21. 项目目录结构

```
mall/
├── pom.xml                          # 父 POM
├── mall-common/                     # 公共模块
│   ├── pom.xml
│   └── src/main/java/com/carl/mall/common/
│       ├── result/                  # 统一返回体
│       ├── exception/               # 异常处理
│       ├── jwt/                     # JWT 工具
│       └── constant/                # 常量
├── mall-gateway/                    # 网关
│   ├── pom.xml
│   └── src/main/java/com/carl/mall/gateway/
│       ├── filter/                  # 全局过滤器
│       └── config/                  # 配置
├── mall-user/                       # 用户服务
│   ├── pom.xml
│   └── src/main/java/com/carl/mall/user/
│       ├── controller/
│       ├── service/
│       ├── mapper/
│       └── entity/
├── mall-shop/                       # 商家服务
│   ├── pom.xml
│   └── src/main/java/com/carl/mall/shop/
│       ├── controller/
│       ├── service/
│       ├── mapper/
│       └── entity/
├── mall-order/                      # 订单服务
│   ├── pom.xml
│   └── src/main/java/com/carl/mall/order/
│       ├── controller/
│       ├── service/
│       ├── mapper/
│       ├── entity/
│       └── mq/                      # MQ 消费者
├── mall-dispatch/                   # 派单服务
│   ├── pom.xml
│   └── src/main/java/com/carl/mall/dispatch/
│       ├── controller/
│       ├── service/
│       ├── mapper/
│       ├── entity/
│       ├── strategy/                # 派单策略
│       ├── geo/                     # Redis GEO 封装
│       └── batch/                   # 批次调度器
├── mall-sim/                        # 仿真器
│   ├── pom.xml
│   └── src/main/java/com/carl/mall/sim/
├── mall-h5/                         # 前端
│   ├── package.json
│   ├── vite.config.ts
│   └── src/
│       ├── views/
│       │   ├── user/
│       │   ├── rider/
│       │   └── admin/
│       ├── components/
│       └── utils/
└── sql/                             # 建表脚本
    ├── mall_user.sql
    ├── mall_shop.sql
    ├── mall_order.sql
    └── mall_dispatch.sql
```

---

## 22. 第三方依赖清单

### 22.1 后端依赖（pom.xml）

```xml
<!-- Spring Boot -->
<dependency>
    <groupId>org.springframework.boot</groupId>
    <artifactId>spring-boot-starter-web</artifactId>
    <version>3.2.5</version>
</dependency>

<!-- Spring Cloud -->
<dependency>
    <groupId>org.springframework.cloud</groupId>
    <artifactId>spring-cloud-dependencies</artifactId>
    <version>2023.0.2</version>
    <type>pom</type>
    <scope>import</scope>
</dependency>

<!-- Spring Cloud Alibaba -->
<dependency>
    <groupId>com.alibaba.cloud</groupId>
    <artifactId>spring-cloud-alibaba-dependencies</artifactId>
    <version>2023.0.1.2</version>
    <type>pom</type>
    <scope>import</scope>
</dependency>

<!-- MyBatis-Plus -->
<dependency>
    <groupId>com.baomidou</groupId>
    <artifactId>mybatis-plus-spring-boot3-starter</artifactId>
    <version>3.5.5</version>
</dependency>

<!-- JWT -->
<dependency>
    <groupId>io.jsonwebtoken</groupId>
    <artifactId>jjwt-api</artifactId>
    <version>0.12.5</version>
</dependency>
<dependency>
    <groupId>io.jsonwebtoken</groupId>
    <artifactId>jjwt-impl</artifactId>
    <version>0.12.5</version>
    <scope>runtime</scope>
</dependency>
<dependency>
    <groupId>io.jsonwebtoken</groupId>
    <artifactId>jjwt-jackson</artifactId>
    <version>0.12.5</version>
    <scope>runtime</scope>
</dependency>
```

### 22.2 前端依赖（package.json）

```json
{
  "dependencies": {
    "vue": "^3.4.0",
    "vue-router": "^4.3.0",
    "pinia": "^2.1.7",
    "vant": "^4.8.0",
    "element-plus": "^2.6.0",
    "axios": "^1.6.0"
  },
  "devDependencies": {
    "vite": "^5.0.0",
    "@vitejs/plugin-vue": "^5.0.0",
    "typescript": "^5.3.0"
  }
}
```

### 22.3 特殊安装说明

无。

### 22.4 依赖 EOL 关注

| 依赖 | 当前版本 | EOL 时间 |
|---|---|---|
| Spring Boot 3.2 | 3.2.5 | 2024-11（已过期，建议升级到 3.3） |
| Vue 3 | 3.4.0 | 2026-12 |
| Vant 4 | 4.8.0 | 2027-12 |

---

## 23. 生产环境运维手册

### 23.1 日常运维命令

```bash
# 查看服务状态
systemctl status mall-user

# 重启服务
systemctl restart mall-user

# 查看日志
tail -f /var/log/mall/user.log

# 备份数据库
mysqldump -u mall -p mall_order > backup_$(date +%Y%m%d).sql
```

### 23.2 故障排查

| 现象 | 排查步骤 |
|---|---|
| 网页打不开 | 检查服务是否启动、端口是否监听 |
| 操作慢 | 检查数据库慢查询、Redis 命中率 |
| 派单不可用 | 检查 RabbitMQ 连接、Redis GEO 索引 |
| 数据库异常 | 检查连接池、慢查询日志 |

### 23.3 数据恢复

```bash
# 从备份恢复
mysql -u mall -p mall_order < backup_20261018.sql
```

### 23.4 版本更新+回滚

```bash
# 更新
git pull
mvn clean package -DskipTests
systemctl restart mall-*

# 回滚
git checkout v1.0
mvn clean package -DskipTests
systemctl restart mall-*
```

### 23.5 数据库维护

```sql
-- MySQL 优化
OPTIMIZE TABLE t_order;
OPTIMIZE TABLE t_dispatch_record;

-- 查看慢查询
SHOW VARIABLES LIKE 'slow_query_log';
```

### 23.6 磁盘空间管理

```bash
# 清理日志
find /var/log/mall -name "*.log" -mtime +30 -delete

# 清理临时文件
rm -rf /tmp/mall-*
```

### 23.7 SSL 证书续期

**本期不实现 HTTPS**。

### 23.8 性能基线

| 接口 | P50 | P95 | P99 |
|---|---|---|---|
| 登录 | 50ms | 100ms | 200ms |
| 下单 | 100ms | 200ms | 500ms |
| 派单 | 50ms | 100ms | 200ms |

---

## 24. 成本估算表

| 项目 | V1 投入 | 月度运营 |
|---|---|---|
| 服务器 | 0（本地开发） | 0 |
| 域名 | 0 | 0 |
| 第三方 API | 0 | 0 |
| 开发工具 | 0 | 0 |
| **总计** | **0** | **0** |

---

## 25. 并发承载分析表

已在 9.2 节定义。

---

## 26. CLAUDE.md 文件内容

```markdown
# 类美团外卖平台

## 项目简介
基于 Spring Cloud Alibaba 的微服务外卖平台，核心是派单调度算法的量化对比实验。

## 技术栈
- 后端：Spring Boot 3.2.5 + Spring Cloud 2023.0.2 + MyBatis-Plus 3.5.5
- 数据库：MySQL 8.0.40
- 缓存：Redis 5.0.7
- 消息队列：RabbitMQ 3.8.3
- 前端：Vue 3 + Vant 4 + Element Plus

## PRD 位置
所有开发规范见 docs/PRD.md

## 开发规范
- 代码风格：遵循阿里巴巴 Java 开发手册
- 命名规范：驼峰命名、全小写蛇形表名
- Git 提交格式：`<type>: <subject>`

## 关键命令
```bash
# 启动开发环境
mvn clean package -DskipTests
java -jar mall-gateway/target/mall-gateway-0.0.1-SNAPSHOT.jar

# 运行测试
mvn test

# 构建部署
mvn clean package
```

## 禁止事项
- 不要引入未列依赖
- 不要直接改表结构
- 不要硬编码密钥
- 不要跳过权限校验
- 关键写入必须幂等
- 日志不得输出敏感信息

## 开发红线
- 写第一个功能代码之前，先跑通一个最小异步测试用例
- 所有时间字段统一用 LocalDateTime
- 所有关联查询必须显式声明加载策略
- 测试数据清理必须按 FK 依赖逆序执行
- 测试用独立数据库和独立 Redis db 编号
- 有全局副作用的操作在测试结束后必须清理
- Docker 容器内连接其他服务用服务名
- 前端 API 请求地址不得硬编码协议
```

---

## 27. 上线检查清单

### 27.1 基础设施确认

- [ ] MySQL 启动，4 个库存在
- [ ] Redis 启动，跨侧连接通
- [ ] RabbitMQ 启动，mall 账号可用
- [ ] Nacos 启动，mall 命名空间存在

### 27.2 第三方服务预热

不适用。

### 27.3 灰度发布计划

**本期不实现灰度发布**。

### 27.4 Smoke Test 清单

- [ ] 用户注册/登录
- [ ] 店铺浏览
- [ ] 下单支付
- [ ] 自动派单
- [ ] 骑手接单/送达

### 27.5 快速回滚方案

```bash
git checkout v1.0
mvn clean package -DskipTests
systemctl restart mall-*
```

### 27.6 人工应急准备

- 手动记录订单
- 微信群通知

---

## 28. 附录

### 28.1 种子数据脚本

```sql
-- 插入测试用户
INSERT INTO t_user (username, password, nickname, role) VALUES
('user1', '$2a$10$...', '用户1', 'USER'),
('shop1', '$2a$10$...', '商家1', 'SHOP'),
('rider1', '$2a$10$...', '骑手1', 'RIDER'),
('admin', '$2a$10$...', '管理员', 'ADMIN');

-- 插入测试商家
INSERT INTO t_shop (name, address, lng, lat, status) VALUES
('测试餐厅', '测试地址', 113.66, 34.76, 1);

-- 插入测试菜品
INSERT INTO t_category (shop_id, name, sort) VALUES (1, '热菜', 1);
INSERT INTO t_dish (shop_id, category_id, name, price, status) VALUES
(1, 1, '测试菜品1', 20.00, 1),
(1, 1, '测试菜品2', 30.00, 1);

-- 插入测试骑手
INSERT INTO t_rider (name, phone, status, current_lng, current_lat, capacity) VALUES
('骑手1', '13800138000', 1, 113.66, 34.76, 3);
```

### 28.2 UI 默认方案

- **主色调**：#1890ff（蓝色）
- **字体**：微软雅黑
- **间距**：8px 基准

### 28.3 告警规则

**本期不实现告警**。

### 28.4 V2 规划功能

- 真实支付接入
- 优惠券系统
- 数据大屏
- 链路追踪

### 28.5 交接文档要点

- PRD 文档位置
- 数据库结构
- 部署步骤
- 常见问题

### 28.6 数据合规说明

- **数据保留政策**：永久保留
- **未成年人保护**：不适用
- **隐私协议**：不适用

### 28.7 参考文献

- 《美团外卖派单调度算法研究》
- 《Redis GEO 命令实战》
- 《匈牙利算法原理与实现》

### 28.8 变更记录

| 版本 | 日期 | 变更内容 |
|---|---|---|
| v1.0 | 2026-10-18 | 初始版本 |

---

## 文档结束

**本文档是 Claude Code 开发的唯一真相源。**