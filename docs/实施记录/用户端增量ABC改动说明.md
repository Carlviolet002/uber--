# 用户端前端增量 ABC 改动说明（2026-11-03）

> 范围：仅前端（`mall/mall-h5/src/`），零后端改动。后端接口 `shopList(lng,lat)` 与 `dishes(id)` 本就存在，本次只是把前端接上。
> 验证：`npm run build` ✓ built in 6.79s，无报错。

## A. 视觉打磨
- `src/styles/theme.css`：新增统一令牌 `--mt-shadow` / `--mt-shadow-up` / `--mt-line` / `--mt-card-bg`，避免各页硬编码阴影。
- `src/components/user/ShopCard.vue`：卡片阴影由硬编码改为 `var(--mt-shadow)`，风格更统一。

## B. 定位打通（按距离排序）
- 新增 `src/composables/useGeolocation.js`：`navigator.geolocation` 的 Promise 封装，不支持/用户拒绝均优雅降级返回 `null`。
- 新增 `src/stores/location.js`（Pinia）：缓存用户经纬度到 `localStorage`，刷新后自动恢复，无需重复授权。
- `src/composables/useShopList.js`：当已定位时，把 `{ lng, lat }` 传给 `api.shopList()`；后端 `ShopController.list` 回算 `distanceMeters` 并按距离排序（首页/频道/搜索/收藏四处复用，自动生效）。
- `src/views/user/Home.vue`：顶部新增「定位」按钮，点击授权后按距离重排店铺并提示；失败回退默认顺序。

## ShopCard：展示真实距离
- 优先显示后端回传的 `shop.distanceMeters`（<1000m 显示 `m`，否则 `km`），无定位时回退 mock 距离。

## C. 菜品搜索接真
- `src/views/user/Search.vue`：菜品搜索由纯 mock 改为——对前 **K=8** 家真实店铺并发 `api.dishes(id)`（`Promise.allSettled`），本地按菜名 `includes(key)` 匹配，映射 `{id,name,price,image,shopId,shopName,soldOut}`；无命中或接口全失败则回退 mock 数据兜底。
- 模板支持真实菜品图（`image`）与「已售罄」标记；mock 菜品仍走 emoji 展示，二者兼容。

## 影响面
- 首页、频道页、收藏页、搜索页均自动获得「按距离排序 + 真实距离」。
- 无定位权限时完全沿用原有 mock 行为，无回归风险。
