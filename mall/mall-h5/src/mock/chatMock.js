// 聊天模块 mock 降级数据：real 接口不可用（mock 模式 / 服务未起）时，页面仍可演示群聊。
// 与项目既有 D6-C 降级范式一致：页面 silent 调真实接口，catch 后回退这里。

const now = () => new Date().toISOString().slice(0, 19).replace('T', ' ')

export function mockSessions(role) {
  return [
    {
      sessionId: 9001,
      orderNo: 'MOCK-ORDER-001',
      shopName: '演示店铺 · 招牌麻辣烫',
      peerType: 'GROUP',
      peerId: 0,
      lastMsg: '您好，订单已接单，正在备餐～',
      lastTime: now(),
      unread: 1
    },
    {
      sessionId: 9002,
      orderNo: 'MOCK-ORDER-002',
      shopName: '演示店铺 · 麻辣香锅',
      peerType: 'GROUP',
      peerId: 0,
      lastMsg: '骑手已到店，马上为您配送',
      lastTime: now(),
      unread: 0
    }
  ]
}

export function mockMessages(sessionId) {
  return [
    {
      id: 8001,
      sessionId,
      senderId: 1,
      senderRole: 'USER',
      msgType: 'TEXT',
      content: '您好，请问我的订单大概什么时候送到？',
      read: 1,
      createTime: now()
    },
    {
      id: 8002,
      sessionId,
      senderId: 2,
      senderRole: 'SHOP',
      msgType: 'TEXT',
      content: '您好，订单已接单，正在备餐～',
      read: 1,
      createTime: now()
    },
    {
      id: 8003,
      sessionId,
      senderId: 3,
      senderRole: 'RIDER',
      msgType: 'TEXT',
      content: '骑手已到店，马上为您配送～',
      read: 1,
      createTime: now()
    }
  ]
}

export function mockAutoReply(text) {
  if (/催|多久|什么时候|到/.test(text)) return '已为您加急处理，预计 10 分钟内送达，请稍候～'
  if (/地址|在哪|位置/.test(text)) return '配送地址以订单详情为准，如需修改请联系平台客服。'
  return '收到您的消息，我们会尽快处理，感谢理解～'
}
