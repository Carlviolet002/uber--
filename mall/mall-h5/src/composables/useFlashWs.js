// 神抢手纯 WebSocket 单例（非 STOMP）：连接网关 /ws/flash?token=，订阅活动项库存推送 + 接收本用户抢购结果。
// 网关对 /ws/** 直接放行、不注入 header，token 走查询参数由后端 FlashWsHandler 自解析。
// 设计：连接只管「连上/重连」，订阅与回调由页面注册；重连后自动恢复订阅。
let ws = null
let retry = 0
let reconnectTimer = null
let subs = new Set() // 已订阅的 itemId 集合（重连后恢复）
// 多订阅者：首页与秒杀弹窗会同时监听库存/结果，单回调会互相覆盖，故改为回调集合
let stockCbs = new Set() // (itemId, stock, msg) => void
let resultCbs = new Set() // (result) => void
let stateCbs = new Set() // (state) => void
let lastToken = ''
let manualClose = false

const MAX_DELAY = 30000

function emit(state) {
  stateCbs.forEach((cb) => {
    try {
      cb(state)
    } catch (e) {
      /* 监听异常不影响连接 */
    }
  })
}

function urlOf(token) {
  const proto = location.protocol === 'https:' ? 'wss' : 'ws'
  return `${proto}://${location.host}/ws/flash?token=${encodeURIComponent(token || '')}`
}

function scheduleReconnect() {
  if (manualClose || reconnectTimer) return
  retry += 1
  const delay = Math.min(1000 * Math.pow(2, retry - 1), MAX_DELAY)
  emit('reconnecting')
  reconnectTimer = setTimeout(() => {
    reconnectTimer = null
    connectFlashWs(lastToken)
  }, delay)
}

/** 打开/复用连接。token 缺省从 localStorage 取；重复调用同 token 不重建 */
export function connectFlashWs(token) {
  const t = token || localStorage.getItem('token') || ''
  if (ws && (ws.readyState === WebSocket.OPEN || ws.readyState === WebSocket.CONNECTING) && lastToken === t && !manualClose) {
    emit('connected')
    return
  }
  manualClose = false
  lastToken = t
  if (ws) {
    try {
      ws.onclose = null
      ws.close()
    } catch (e) {
      /* ignore */
    }
    ws = null
  }
  if (!t) {
    emit('error')
    return
  }
  emit('connecting')
  try {
    ws = new WebSocket(urlOf(t))
  } catch (e) {
    emit('error')
    scheduleReconnect()
    return
  }
  ws.onopen = () => {
    retry = 0
    emit('connected')
    // 重连后恢复订阅
    subs.forEach((itemId) => sendSub(itemId))
  }
  ws.onmessage = (ev) => {
    let msg
    try {
      msg = JSON.parse(ev.data)
    } catch (e) {
      return
    }
    if (msg.itemId != null && msg.stock != null) {
      stockCbs.forEach((cb) => {
        try {
          cb(Number(msg.itemId), Number(msg.stock), msg)
        } catch (e) {
          /* 监听异常不影响连接 */
        }
      })
    }
    if (msg.status != null) {
      resultCbs.forEach((cb) => {
        try {
          cb(msg)
        } catch (e) {
          /* 监听异常不影响连接 */
        }
      })
    }
  }
  ws.onclose = () => {
    emit('disconnected')
    scheduleReconnect()
  }
  ws.onerror = () => emit('error')
}

function sendSub(itemId) {
  if (ws && ws.readyState === WebSocket.OPEN) {
    ws.send(JSON.stringify({ type: 'sub', itemId: Number(itemId) }))
  }
}

/** 订阅某活动项的实时库存（幂等：重复订阅同一 itemId 不重复 send） */
export function subscribeFlashItem(itemId) {
  const id = Number(itemId)
  if (subs.has(id)) return
  subs.add(id)
  sendSub(id)
}

/** 取消订阅 */
export function unsubscribeFlashItem(itemId) {
  subs.delete(Number(itemId))
}

/** 监听连接状态：connecting / connected / disconnected / reconnecting / error */
export function onFlashWsState(cb) {
  stateCbs.add(cb)
  return () => stateCbs.delete(cb)
}

/** 监听库存推送（支持多订阅者，互不覆盖） */
export function onFlashStock(cb) {
  stockCbs.add(cb)
  return () => stockCbs.delete(cb)
}

/** 监听抢购结果推送（支持多订阅者，互不覆盖） */
export function onFlashResult(cb) {
  resultCbs.add(cb)
  return () => resultCbs.delete(cb)
}

/** 主动关闭并停止重连（页面卸载时） */
export function disconnectFlashWs() {
  manualClose = true
  if (reconnectTimer) {
    clearTimeout(reconnectTimer)
    reconnectTimer = null
  }
  subs.clear()
  if (ws) {
    try {
      ws.onclose = null
      ws.close()
    } catch (e) {
      /* ignore */
    }
    ws = null
  }
  emit('disconnected')
}
