// 聊天身份解析：后端 ChatContext.identity() 规则为 USER=userId、SHOP/RIDER=peerId。
// 登录返回的 LoginResult 没有 shopId/riderId，故：
//   商家 → 复用 shopStats.ensureShopId()（/api/shop/mine，含多级兜底）
//   骑手 → userInfo.userId（已核实 riderId == userId，RiderService.ensureRider 用同一 ID 懒建档）
//   用户 → 不传 peerId，后端取网关注入的 X-User-Id
import { useUserStore } from '@/stores/user'
import { useShopStatsStore } from '@/stores/shopStats'

/** 按当前所在端推断聊天角色（多角色账号以「当前端」为准，不自动猜测） */
export function chatRoleOf(path) {
  if (path.startsWith('/shop')) return 'SHOP'
  if (path.startsWith('/rider')) return 'RIDER'
  return 'USER'
}

/** 解析 {role, peerId}，供所有 chat REST 与 WS 连接复用 */
export async function resolveChatIdentity(role) {
  const user = useUserStore()
  if (role === 'SHOP') {
    const sid = await useShopStatsStore().ensureShopId()
    return { role, peerId: sid == null ? null : Number(sid) }
  }
  if (role === 'RIDER') {
    const uid = Number(user.userInfo.userId ?? user.userInfo.id)
    return { role, peerId: Number.isFinite(uid) && uid > 0 ? uid : null }
  }
  return { role: 'USER', peerId: null }
}

/** 组装成 axios params / URLSearchParams 通用对象（null 不传） */
export function chatParams(identity, extra = {}) {
  const p = { role: identity.role, ...extra }
  if (identity.peerId != null) p.peerId = identity.peerId
  return p
}
