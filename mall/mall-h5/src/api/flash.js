// 神抢手（秒杀）模块 REST 接口（mall-order，网关 /api/flash/**）。
// 三端共用：用户端浏览/抢购、商家端报名、管理端活动生命周期与审核。
// 所有接口走统一 request（自动带 token、{code,msg,data} 解包）。
import request from './request'

export const flashApi = {
  // ===== 用户端 =====
  // 进行中的活动列表
  flashActivities: () => request.get('/api/flash/activities'),
  // 秒杀菜单静态层（CDN 可缓存，不含库存）— 动静分离：静态走此接口，动态库存走 WS
  flashMenu: (activityId) => request.get('/api/flash/menu', { params: { activityId } }),
  // 活动下的秒杀项（含实时库存）— WS 不可用时降级轮询
  flashItems: (activityId) => request.get('/api/flash/items', { params: { activityId } }),
  // 抢购（快路径：幂等 → Lua 扣减 → 受理中）
  flashGrab: (d) => request.post('/api/flash/grab', d),
  // 抢购结果查询（WS 不可用时轮询降级）
  flashGrabResult: (idempotentKey) =>
    request.get('/api/flash/grab/result', { params: { idempotentKey } }),

  // ===== 商家端 =====
  // 可报名活动（草稿/已发布/进行中）
  flashMerchantActivities: () => request.get('/api/flash/merchant/activities'),
  // 报名：选本店真实 dish + 真实优惠 + 真实库存
  flashMerchantSignup: (d) => request.post('/api/flash/merchant/item', d),
  // 我的报名项
  flashMerchantItems: (shopId) => request.get('/api/flash/merchant/items', { params: { shopId } }),
  // 改库存/优惠（仅活动未开启前）
  flashMerchantUpdate: (d) => request.post('/api/flash/merchant/item/update', d),

  // ===== 管理端 =====
  // 活动列表（全部）
  flashAdminActivities: () => request.get('/api/flash/admin/activities'),
  // 创建活动
  flashAdminCreate: (d) => request.post('/api/flash/admin/activity', d),
  // 发布
  flashAdminPublish: (id) => request.post('/api/flash/admin/activity/' + id + '/publish'),
  // 开启（预热库存）
  flashAdminOpen: (id) => request.post('/api/flash/admin/activity/' + id + '/open'),
  // 关闭
  flashAdminClose: (id) => request.post('/api/flash/admin/activity/' + id + '/close'),
  // 结算
  flashAdminSettle: (id) => request.post('/api/flash/admin/activity/' + id + '/settle'),
  // 活动下的报名项
  flashAdminItems: (id) => request.get('/api/flash/admin/activity/' + id + '/items'),
  // 审核报名项：pass=true 上架 / false 下架
  flashAdminAudit: (itemId, pass) =>
    request.post('/api/flash/admin/item/' + itemId + '/audit', null, { params: { pass } }),
  // 手动触发对账（Redis↔DB 修复 + 僵尸单回收）
  flashAdminReconcile: () => request.post('/api/flash/admin/reconcile')
}
