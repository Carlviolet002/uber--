# CDN 模拟 MVP 开发实现方案（待审批）

> 状态：**方案阶段，未执行任何改动**。请过目，确认后再按此实施。
> 目标：用本地 nginx 模拟 CDN 边缘缓存，让两类 GET 不再打到服务器——
> ① 静态资源（JS/CSS）强缓存；② 公开业务 GET 短 TTL 缓存。
> 设计原则：**零后端改动、零前端改动**，只新增一个 nginx 配置文件。

---

## 一、方案定位与边界

| 项目 | 本 MVP 做 | 本 MVP 不做 |
|---|---|---|
| 静态资源 | ✅ nginx 直接 serve，强缓存 1 年 | — |
| 公开 GET | ✅ 店铺详情/菜品/分类/评价，30s 短缓存 | ❌ 秒杀 items（含实时库存） |
| 个人数据 | ❌ 订单/地址/聊天/未读，一律不缓存 | 保持原样 |
| 鉴权 | ❌ 不改 JwtAuthFilter、不改白名单 | 保持原样 |
| 前端 | ❌ 不改任何代码 | 保持原样 |
| 云资源 | ❌ 不买 OSS、不买 CDN、不碰备案 | 保持原样 |

**为什么能零改动**：前端 `baseURL: ''` 用相对路径，打包后由 nginx 同源 serve；这些公开接口本就不读 `X-User-Id`，响应与身份无关，nginx 按 URL 缓存安全；缓存未命中时前端照常带 token 回源，网关校验无感。

---

## 二、架构与数据流

```
浏览器
  │
  ▼
nginx :8086（本地模拟 CDN 边缘节点）
  ├─ /assets/*.js|css       → 本地 dist 静态文件，强缓存 1 年（不打服务器）
  ├─ /api/shop/{id}/dishes  → proxy_cache 命中直接返回；未命中回源网关（短 TTL 30s）
  │  /api/shop/{id}/categories
  │  /api/shop/{id}/reviews
  │  /api/shop/{id}
  ├─ /api/flash/items       → 含实时库存，显式禁止缓存，直接透传网关
  ├─ 其余 /api/**           → 直接透传网关，不缓存
  └─ SPA 路由               → try_files 兜底 index.html
                                  │
                                  ▼
                          网关 :8080 → 微服务
```

**双层角色说明**：nginx 同时是"静态资源服务器"和"反向代理缓存层"。压测 API 性能时 JMeter 直接打 8080（绕过 nginx）；验证缓存效果时打 8086（经过 nginx）。两者互不干扰。

---

## 三、前置条件

1. 本机安装 nginx（Windows 用 nginx.org 官方 zip 解压即可，无需安装服务）；
2. 端口选 **8086**（避开 8080 网关、5173 Vite dev）；
3. 前端已能 `npm run build` 产出 `dist/`；
4. 网关 8080 与相关微服务已启动（回源需要）。

---

## 四、实施步骤

### Step 1：构建前端产物
```bash
cd F:\WinData\毕设qoder\mall\mall-h5
npm run build
# 产出 dist/ 目录
```

### Step 2：新增 nginx 配置文件
新建 `deploy/nginx/mall-cdn.conf`（完整配置见第五节）。

### Step 3：启动 nginx
```bash
# Windows（在 nginx 解压目录）
start nginx
# 或指定配置
nginx.exe -c F:\WinData\毕设qoder\deploy\nginx\mall-cdn.conf
```

### Step 4：验证缓存效果（验收标准见第七节）

### Step 5：压测确认不受影响
JMeter 目标仍填 `http://localhost:8080`，与基线对比。

---

## 五、完整 nginx 配置（`deploy/nginx/mall-cdn.conf`）

```nginx
worker_processes  1;
events { worker_connections 1024; }

http {
    include       mime.types;
    default_type  application/octet-stream;
    sendfile      on;

    # ===== 模拟 CDN 边缘缓存区 =====
    proxy_cache_path /tmp/mall-cdn-cache levels=1:2 keys_zone=mall_cdn:10m
                     inactive=5m max_size=100m;

    upstream mall_gateway { server 127.0.0.1:8080; }

    server {
        listen       8086;
        server_name  localhost;
        root         F:/WinData/毕设qoder/mall/mall-h5/dist;
        index        index.html;

        # 缓存命中状态写入响应头，便于验证（MISS / HIT）
        add_header X-Cache-Status $upstream_cache_status always;

        # ---------- 1) 静态资源：强缓存 1 年 ----------
        location ~* \.(js|css|woff2?|png|jpg|jpeg|svg|ico)$ {
            expires 1y;
            add_header Cache-Control "public, immutable";
            try_files $uri =404;
        }

        # ---------- 2) 公开 GET：短 TTL 缓存 ----------
        # 仅 4 个接口；路径参数有限（店铺 id 个位数），key 可控
        location ~ ^/api/shop/[0-9]+(/dishes|/categories|/reviews)?$ {
            proxy_pass http://mall_gateway;
            proxy_cache mall_cdn;
            # key 不含 Authorization：响应与身份无关，按 URL 缓存
            proxy_cache_key "$scheme$request_method$host$request_uri";
            proxy_cache_valid 200 30s;
            proxy_cache_use_stale error timeout updating;
            proxy_set_header Host $host;
            proxy_set_header X-Real-IP $remote_addr;
            proxy_set_header Authorization $http_authorization;
        }

        # ---------- 3) 秒杀 items：含实时 stock，显式禁止缓存 ----------
        location = /api/flash/items {
            proxy_pass http://mall_gateway;
            proxy_set_header Host $host;
            proxy_set_header Authorization $http_authorization;
            add_header Cache-Control "no-store" always;
        }

        # ---------- 4) 其余 API：透传不缓存 ----------
        location /api/ {
            proxy_pass http://mall_gateway;
            proxy_set_header Host $host;
            proxy_set_header X-Real-IP $remote_addr;
            proxy_set_header Authorization $http_authorization;
        }

        # ---------- 5) SPA history 路由兜底 ----------
        location / {
            try_files $uri $uri/ /index.html;
        }
    }
}
```

**location 匹配说明**：nginx 先精确匹配（`=`），再按配置顺序匹配正则（`~`），最后普通前缀。所以 `/api/flash/items` 精确命中第 3 块，`/api/shop/1/dishes` 命中第 2 块，其余 `/api/**` 落到第 4 块。顺序已排好，不要调换。

---

## 六、改动清单

| 类型 | 文件 | 动作 |
|---|---|---|
| 新增 | `deploy/nginx/mall-cdn.conf` | 新建（第五节完整内容） |
| 构建 | `mall/mall-h5/dist/` | `npm run build` 生成 |
| 后端 | 无 | 零改动 |
| 前端 | 无 | 零改动 |
| 配置 | 网关白名单 | 不改（保持鉴权，回源带 token 即可） |

---

## 七、验收标准（可勾选）

- [ ] **静态资源强缓存**：`curl -I http://localhost:8086/assets/<某个js文件>` 返回 `Cache-Control: public, immutable` 且 `max-age=31536000`
- [ ] **公开 GET 首次 MISS**：带 token 请求 `/api/shop/1/dishes`，响应头 `X-Cache-Status: MISS`
- [ ] **公开 GET 再次 HIT**：同样请求第二次，响应头 `X-Cache-Status: HIT`
- [ ] **确实不打服务器**：HIT 时网关 access log 无该请求记录（或有 nginx 命中日志为准）
- [ ] **秒杀 items 不缓存**：连续两次 `/api/flash/items?activityId=1` 均为 MISS/无缓存头，且带 `Cache-Control: no-store`
- [ ] **个人数据不缓存**：`/api/order/list`、`/api/user/address` 无 `X-Cache-Status: HIT`
- [ ] **压测不受影响**：JMeter 打 8080 的基线与启用 nginx 后对比，差异在噪声范围内

---

## 八、风险与边界（答辩要主动讲）

| 风险 | 处理 | 话术 |
|---|---|---|
| 带 Authorization 的请求被 nginx 缓存 | 本地模拟环境可接受；生产 CDN 需拆出公开接口（去掉 token） | "本地用 nginx 等价模拟，生产环境对应 CDN 的公开路径缓存" |
| 30s 内卖家改价/售罄，用户看到旧数据 | 短 TTL 换性能，最终一致性 | "展示型数据容忍秒级延迟，强一致数据走 Redis+Lua 不缓存" |
| `/api/shop/list` 带经纬度，缓存 key 爆炸 | **本 MVP 不缓存 list**；后续可按城市网格归并 | "动态参数接口暂不缓存，作为后续优化" |
| nginx 缓存命中绕过 JWT 校验 | 只对与身份无关的公开接口做 | "公开展示数据无需鉴权，个人数据严格回源校验" |

---

## 九、工作量

| 步骤 | 人天 |
|---|---|
| 构建前端 + 写 nginx 配置 | 0.5 天 |
| 启动 + 验证缓存命中 | 0.5 天 |
| 压测对比 + 答辩材料整理 | 0.5 天 |
| **合计** | **约 1.5 天** |

---

## 十、答辩话术（可直接用）

> "我用 nginx 在本地模拟了 CDN 边缘缓存，把缓存分成四层：浏览器缓存、nginx/CDN 边缘缓存、应用 Redis 缓存、数据库。核心是**数据分级**——静态资源强缓存一年；店铺详情、菜品、分类、评价这些公开展示数据用 30 秒短缓存；秒杀商品因为含实时库存、订单地址这些个人数据，全部强制回源。nginx 缓存命中直接返回，不打网关；压测时我直接打网关 8080，nginx 不在链路上，所以不影响压测数据。"
