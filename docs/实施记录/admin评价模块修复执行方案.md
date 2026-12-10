# admin 评价模块修复执行方案

> 编制：2026-11-10 10:57　｜　状态：**待确认，尚未执行**
> 适用工程：`F:\WinData\毕设qoder\mall`（mall 多模块外卖微服务）

---

## 0. 基线：本方案之前已落地的改动

| 日期 | 改动 | 验证 |
|---|---|---|
| 11-06 | 后端 `OrderVO.reviewed` + `OrderService.toVO()` 拷贝 | 38 单测全绿、5 服务 fat jar 完整 |
| 11-06 | 评价后「去评价」→「已评价」灰色禁用（详情页 `ops` + 列表页 `btns`） | `npm run build` ✓ |
| 11-06 | 自提展示：Checkout「期望自提」并保留时间、商家端按 `deliveryType` 显示标签、OrderDetail 用户自提/隐藏地址/自提进度条与横幅 | `npm run build` ✓ |
| 11-06 | 10 个 user 页收进 `/user` children，底部 4 Tab 常驻；`UserLayout.active` 高亮映射；Cart 结算栏上移 50px | `npm run build` ✓ |
| 11-10 | 遮挡回归修复：`ShopDetail.vue` 的 `van-action-bar` 上移 50px、占位 60→110px；`Checkout.vue`/`OrderDetail.vue` 底部内边距 24→74px | `npm run build` ✓ 7.52s，后端 jar 未动 |

**结论**：基线代码已构建、可运行；本方案只处理 admin 评价模块分析中发现的问题，不推翻上述改动。

---

## 1. 目标与范围

修复 admin 评价模块的 **功能性缺陷**（下架不生效、建库脚本缺列），并补齐 **平台回复的可见性** 与 **自提单评价语义**。

**不做**（本轮明确排除，避免过度扩散）：审核留痕表、用户昵称跨服务回填、审核状态改「先审后发」、评分统计、图片上传。理由：都涉及新增表/迁移或业务流程变更，收益低于风险，列为未来工作。

---

## 2. 待修问题清单（来自模块分析）

| # | 问题 | 级别 | 影响 |
|---|---|---|---|
| 1 | 「下架」只写 `audit_status=2`，`detail()` / `listByShop()` 无审核过滤 | **P0** | 被下架的违规评价仍对用户、商家可见，审核形同改标签 |
| 2 | `sql/mall_db_schema.sql` / `sql/mall_order.sql` 的 `t_review` 缺 007 的 4 列 | **P0** | 从零建库后 admin 三个接口因缺列报错（现有 real 库已跑过 007，不受影响） |
| 3 | 平台回复只在 admin 页面渲染，用户端/商家端接口有数据但页面不显示 | P1 | 平台说明触达不到 C 端；「下架 + 官方说明」组合不可用 |
| 4 | `shopReply` / `platformReply` 分列，但共用 `reply_time` + `reply_by` 单列 | P1 | 平台后回复会覆盖商家端显示的「商家回复时间」与 admin 的「回复来源」 |
| 5 | 自提单 `riderId=null`，但 `submit()` 无条件校验 5 项评分、弹窗仍显示骑手评分 | P1 | 自提单要给不存在的骑手打分，语义不一致 |
| 6 | 无审核人/驳回原因留痕、`userNickname` 恒空、表格信息密度低、`keyword` 只搜内容 | P2 | 可追溯性与体验问题，非阻塞 |

---

## 3. 推荐执行范围（我的判断）

| 批次 | 内容 | 建议 |
|---|---|---|
| **批次 1** | #1 下架过滤 + #2 建库脚本补列 + `submit()` 显式置 `auditStatus=1` | **必做**，改动小、收益最大 |
| **批次 2** | #3 平台回复 C 端可见 + #4 回复串线轻量修法 + #5 自提评分语义 | **建议一起做**，都是前端为主 + 少量后端 |
| **批次 3** | #6 全部 | **本轮不做**，除非答辩要冲亮点 |

---

## 4. 逐项改动明细

### 4.1 【P0】C 端查询过滤已下架评价

**文件**：`mall-order/src/main/java/com/carl/mall/order/service/ReviewService.java`

- `listByShop()`（L106-112）：在 `LambdaQueryWrapper` 上加审核状态条件。
- `detail()`（L89-101）：查 `Review` 时同样加条件；查不到按「未评价/不可见」返回 `null`。
- 抽一个私有方法复用，避免两处重复：

```java
// 仅排除「已下架」；NULL 视为未审核（放行），兼容 007 之前的历史数据
private LambdaQueryWrapper<Review> visibleFilter() {
    return new LambdaQueryWrapper<Review>()
        .and(w -> w.isNull(Review::getAuditStatus)
                   .or().ne(Review::getAuditStatus, 2));
}
```

- `listByShop`：`visibleFilter().eq(Review::getShopId, shopId).orderByDesc(Review::getCreateTime)`
- `detail`：`visibleFilter().eq(Review::getOrderId, order.getId())`

⚠️ **两个坑**：
1. 不能只写 `.ne(Review::getAuditStatus, 2)`——SQL 里 `NULL <> 2` 结果为 NULL，历史 NULL 行会被误过滤。必须用 `isNull().or().ne()`。
2. **admin 的 `listPage()` 绝不能加过滤**：平台必须能看到并处置被下架评价。

### 4.2 【P0】`submit()` 显式设置审核状态

**同文件** `submit()`（L63-78）在 `review.setCreateTime(now)` 附近加：

```java
review.setAuditStatus(1);   // 先发后审：1 通过；不依赖 DDL 默认值
```

好处：语义显式、不依赖 `DEFAULT 1`；将来若切「先审后发」，只改这一处即可。

### 4.3 【P0】从零建库脚本补 4 列

**文件**：
- `sql/mall_db_schema.sql` → `CREATE TABLE t_review`（L166-184）
- `sql/mall_order.sql` → `CREATE TABLE t_review`（L76-96）

在 `reply_time DATETIME` 之后补：

```sql
audit_status TINYINT NOT NULL DEFAULT 1 COMMENT '审核状态 1通过 2下架',
audit_time DATETIME DEFAULT NULL COMMENT '审核时间',
platform_reply VARCHAR(512) DEFAULT NULL COMMENT '平台回复',
reply_by VARCHAR(16) DEFAULT NULL COMMENT '回复来源 SHOP/PLATFORM',
```

对齐 mock `mall-order/src/main/resources/schema.sql`（L88-91）与 `sql/007_admin_review.sql`。

⚠️ **现有 real 库无需执行任何 SQL**——007 已执行过、列已存在。这一步只保证「用总 DDL 全新初始化」时不再缺列。**不新增迁移脚本**。

### 4.4 【P1】平台回复对 C 端可见

**商家端** `mall-h5/src/views/shop/Reviews.vue`：在「商家回复区」之后加独立块，样式与商家回复区分（如浅蓝底）：

```html
<div v-if="r.platformReply" class="platform-reply-box">
  <div class="reply-label">平台回复</div>
  <div class="reply-text">{{ r.platformReply }}</div>
</div>
```

**用户端** `mall-h5/src/views/user/OrderDetail.vue`：
- `api/index.js` 已有 `getReview(no)`（`GET /api/order/{no}/review`），但**全前端无调用**——本步等于新增「我的评价」展示能力。
- 当 `reviewed.value === true` 时，在 `load()` 后拉 `getReview(orderNo)`，在操作按钮组上方加一张卡：展示自己提交的评分/内容 + 平台回复（若有）。
- 返回 `null`（未评价或已被下架）时不渲染卡片；「已评价」灰按钮仍由 `order.reviewed` 控制，**不受影响**。

### 4.5 【P1】回复串线的轻量修法（不动表结构）

后端**不改**，`replyBy` 保留但不再作为唯一展示依据：

| 端 | 改法 |
|---|---|
| `shop/Reviews.vue` | 「商家回复（{{ fmtTime(r.replyTime) }}）」去掉时间显示（该列会被平台回复覆盖），只留文案；或改文案「商家回复」 |
| `admin/ReviewManage.vue` | 「回复来源」列改为按 `row.shopReply` / `row.platformReply` 是否存在分别显示两个标签；表格新增「商家回复」列 |

> 若以后要精确记录两边各自的时间，再加 `shop_reply_time` / `platform_reply_time` 两列并写迁移 009（**列为二期，本轮不做**）。

### 4.6 【P1】自提单评价语义

**后端** `ReviewService.submit()`：
- 按 `order.getDeliveryType()` 判断；`PICKUP` 时跳过 `riderScoreService` / `riderScoreSpeed` 的 `validateScore`。
- ⚠️ **DB 列 `rider_score_service` / `rider_score_speed` 是 `INT NOT NULL` 且无默认值**（三处 schema 一致），实体字段为 `Integer` 可空 → 若置 `null`，MyBatis-Plus 不写该列 → insert 违反 NOT NULL 报错。
- **因此自提单必须显式写 `0`**（表示「不适用」），不要写 null；不要改 DDL。

**前端** `user/OrderDetail.vue`：
- 评价弹窗的「骑手评分」组用 `v-if="!isPickup"` 包裹。
- `onSubmitReview` 的 5 项校验与提交参数按 `isPickup` 条件化；自提单不传骑手两项（后端兜底写 0）。
- 配送单保持 5 项评分不变。

---

## 5. 执行顺序与职责

> ⚠️ **当前服务已由你开启（11-10 09:40）**。后端改动涉及 `mall-order`，重打包前必须先停 8083，否则 jar 被锁 → 瘦 jar（<1MB、无 Start-Class），启动报 `no main manifest attribute`。

| 步 | 内容 | 执行者 | 前置 / 备注 |
|---|---|---|---|
| 1 | 确认方案范围（批次 1 还是 1+2） | **你** | 见 §8 待确认 |
| 2 | 改后端：`ReviewService.java`（4.1 / 4.2 / 4.6） | 我 | — |
| 3 | 改 SQL：`mall_db_schema.sql` / `mall_order.sql`（4.3） | 我 | 纯文件，不动现有库 |
| 4 | 改前端：`shop/Reviews.vue`、`user/OrderDetail.vue`、`admin/ReviewManage.vue`（4.4 / 4.5 / 4.6） | 我 | 可与 2、3 并行 |
| 5 | **停 8083（order 服务）** | **你** | 🔴 必须；其余服务可继续运行 |
| 6 | `mvn -o test -pl mall-common,mall-order,mall-dispatch -am` → 38 用例全绿 | 我 | 离线、不起中间件 |
| 7 | `mvn -o clean package -DskipTests -pl mall-order -am` → 校验 fat jar | 我 | 只需 order（common 未改）；也可全量 5 服务 |
| 8 | `npm run build` | 我 | `mall-h5` 目录 |
| 9 | 校验产物：order jar 含 `BOOT-INF` + `Start-Class`；dist 含新文案 | 我 | — |
| 10 | **重启 order 服务 + 刷新浏览器** | **你** | 前端资源 hash 变了，必要时 Ctrl+F5 |
| 11 | 按 §7 验收 | 你 / 我 | 有问题把日志发我 |

**启动要点**（交给你的那份）：order 用主 jar；dispatch 若也重启必须用 `-exec.jar`；启动前清 `SERVER__PORT`、`chcp 65001` + JVM `-Dfile.encoding=UTF-8`；`--spring.profiles.active=real`；WSL 中间件就绪。

---

## 6. 构建与部署影响面

| 范围 | 是否动 | 说明 |
|---|---|---|
| `mall-order` 源码 | ✅ | 需重打包，用户先停 8083 |
| `mall-user` / `mall-shop` / `mall-dispatch` / `mall-gateway` | ❌ | 源码未改，jar 不用重打 |
| 前端 `mall-h5` | ✅ | `npm run build`，静态资源刷新即可 |
| **现有 real 库** | ❌ | **无需执行任何 SQL**（007 已跑过，列已存在） |
| 新增迁移脚本 | ❌ | 本方案不新增 SQL 文件 |
| 三处 schema 中的 mock `schema.sql` | ❌ | 已同步，不用改 |

---

## 7. 验收清单

**下架生效（P0）**
1. 用户完成一单并提交评价 → admin 评价管理看到该条，状态「已通过」。
2. admin 点「下架」→ 状态变「已下架」，**admin 列表仍能看到该条**（不过滤）。
3. 商家端评价列表 → 该条消失；用户端订单详情 → 「我的评价」卡不显示（接口返回 null）。
4. 点「通过」可恢复 → 商家端、用户端重新可见。

**平台回复可见（P1）**
5. admin 对该评价写平台回复 → 商家端评价页出现独立「平台回复」块；用户端订单详情出现平台回复。
6. 商家回复与平台回复同时存在时，两端各自显示，商家端不再显示被覆盖的时间。

**自提评分（P1）**
7. 自提单完成后点「去评价」→ 弹窗**没有**骑手评分两项 → 提交成功；DB 骑手两项为 0。
8. 配送单评价仍为 5 项 → 提交成功；DB 评分正常。

**回归**
9. 评价后按钮仍是「已评价」灰、不可点（`order.reviewed` 链路不受影响）。
10. 底部 4 Tab 在所有 user 页常驻；ShopDetail 购物车栏、Checkout 提交按钮无遮挡。
11. `node mall/scripts/smoke-real.mjs` → 35/35。

**可选**
12. 用 `sql/mall_db_schema.sql` 在一个空库初始化 → admin 评价三接口不报缺列。

---

## 8. 风险与回滚

| 风险 | 应对 |
|---|---|
| 打包前未停 8083 → 瘦 jar | 步骤 5 由你停服；打包后我必校验 `BOOT-INF` + `Start-Class` 再交付 |
| 下架过滤是**行为变更**：已有被下架评价会从 C 端消失 | 符合预期；如需保留，把条件改成仅对 `content` 打标而不隐藏 |
| `.ne()` 的 NULL 语义坑 | 已按 4.1 用 `isNull().or().ne()` 规避 |
| 自提评分置 0 而非 null | 已规避 NOT NULL 约束；目前无骑手评分统计功能，不受影响 |
| 用户端新增「我的评价」卡 | 纯新增，最坏情况是接口返回 null 时不渲染，不影响现有按钮 |
| 回滚 | 后端改动集中在 `ReviewService` 三个方法；前端均为独立展示块。恢复文件后重新打包/build 即可，**无数据库变更需回滚** |

---

## 9. 待你确认

1. **范围**：只做批次 1（P0，约 3 个文件），还是批次 1+2（含平台回复可见、自提评分，约 6 个文件）？→ 我推荐 **1+2 一次做完**，避免二次停服重打包。
2. **平台回复是否要给用户端看**：需要在用户订单详情页新增「我的评价」展示区（目前用户端连自己的评价都不展示）。若不想扩，可只做商家端。
3. **自提评分**是否纳入本轮。
4. **审核流程**是否维持「先发后审」（`audit_status=1` 默认通过）→ 我推荐**维持**，改成默认待审会改变业务语义、且 C 端过滤逻辑要跟着调整。
5. 执行时由你停 8083，我打包，你再开服——沿用这个分工吗？

确认后我按 §5 顺序执行，全程不擅自停/启服务。
