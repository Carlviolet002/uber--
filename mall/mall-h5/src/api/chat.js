// 聊天模块 REST 接口（mall-chat）。全部 silent：real 优先，失败由页面/ composable 静默降级到 mock。
// 注意：/session/{id}/messages 后端已加归属校验（P0），role 必填，SHOP/RIDER 还需 peerId。
import request from './request'

export const chatApi = {
  chatEnsure: (d) => request.post('/api/chat/session/ensure', d, { silent: true }),
  chatSessions: (p) => request.get('/api/chat/sessions', { params: p, silent: true }),
  // 会话详情（聊天室标题：店铺名 / 订单号）
  chatSessionInfo: (id, p) =>
    request.get('/api/chat/session/' + id + '/info', { params: p, silent: true }),
  chatMessages: (id, p) =>
    request.get('/api/chat/session/' + id + '/messages', { params: p, silent: true }),
  chatReadAll: (id, p) =>
    request.post('/api/chat/session/' + id + '/read-all', null, { params: p, silent: true }),
  chatUnread: (p) => request.get('/api/chat/unread', { params: p, silent: true })
}
