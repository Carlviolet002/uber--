// STOMP over WebSocket 单例连接（@stomp/stompjs）。
// 网关对 /ws/** 直接放行、不校验 header，故 token 必须走查询参数，由后端握手拦截器自解析。
// 连接只管「连上/重连」，订阅由页面在 state=connected 时调 subscribeSession（幂等，重连后可恢复）。
import { Client } from '@stomp/stompjs'

let client = null
let connKey = ''
let subs = new Map()
let errorCb = null
let stateCb = null
let lastArgs = null
let retry = 0
let timer = null
let enabled = true
let errorSubscribed = false

const MAX_DELAY = 30000

function emit(state) {
  try {
    if (stateCb) stateCb(state)
  } catch (e) {
    /* 监听器异常不影响连接 */
  }
}

/** mock 模式下关闭 WS（后端没有 /ws/chat，避免无限重连） */
export function setChatWsEnabled(v) {
  enabled = v
  if (!v) teardown()
}

/** 监听连接状态：connecting / connected / disconnected / reconnecting / error / mock */
export function onChatWsState(cb) {
  stateCb = cb
  return () => {
    if (stateCb === cb) stateCb = null
  }
}

export function isChatWsConnected() {
  return !!(client && client.connected)
}

function urlOf(a) {
  const proto = location.protocol === 'https:' ? 'wss' : 'ws'
  const q = new URLSearchParams({ token: a.token || '', role: a.role })
  if (a.peerId != null && a.peerId !== '') q.set('peerId', String(a.peerId))
  return `${proto}://${location.host}/ws/chat?${q.toString()}`
}

function clearSubs() {
  subs.forEach((s) => {
    try {
      s.unsubscribe()
    } catch (e) {
      /* ignore */
    }
  })
  subs.clear()
  errorSubscribed = false
}

function teardown() {
  clearSubs()
  if (timer) {
    clearTimeout(timer)
    timer = null
  }
  if (client) {
    try {
      client.deactivate()
    } catch (e) {
      /* ignore */
    }
    client = null
  }
  connKey = ''
}

/** 建立/复用连接。args: { role, peerId, onError } */
export function connectChat(args) {
  lastArgs = args
  errorCb = args.onError || null
  if (!enabled) {
    emit('mock')
    return
  }
  const token = localStorage.getItem('token') || ''
  const key = `${args.role}|${args.peerId ?? ''}|${token}`
  if (client && client.connected && connKey === key) {
    emit('connected')
    return
  }
  teardown()
  connKey = key
  emit('connecting')

  const active = new Client({
    brokerURL: urlOf({ ...args, token }),
    heartbeatIncoming: 10000,
    heartbeatOutgoing: 10000,
    reconnectDelay: 0, // 自行管理指数退避重连，避免与内置重连竞争
    onConnect: () => {
      if (client !== active) return
      retry = 0
      emit('connected')
      if (!errorSubscribed) {
        // P0：订阅后端 @SendToUser('/queue/errors') 推送的发送失败原因
        client.subscribe('/user/queue/errors', (frame) => {
          let msg = '消息发送失败'
          try {
            const b = JSON.parse(frame.body)
            msg = b.msg || b.message || msg
          } catch (e) {
            /* 非 JSON 用默认文案 */
          }
          if (errorCb) errorCb(msg)
        })
        errorSubscribed = true
      }
    },
    onWebSocketClose: () => {
      if (client !== active) return
      clearSubs()
      emit('disconnected')
      scheduleReconnect()
    },
    onStompError: (frame) => {
      if (client !== active) return
      emit('error')
      if (errorCb) errorCb(frame.headers?.message || '连接异常')
    },
    onWebSocketError: () => { if (client === active) emit('error') }
  })
  client = active
  client.activate()
}

/** 订阅会话广播（幂等：同一 destination 不重复订阅） */
export function subscribeSession(sessionId, onMessage) {
  const dest = '/topic/session/' + sessionId
  if (subs.has(dest)) return subs.get(dest)
  if (!client || !client.connected) return null
  const sub = client.subscribe(dest, (frame) => {
    try {
      onMessage(JSON.parse(frame.body))
    } catch (e) {
      /* 忽略非法帧 */
    }
  })
  subs.set(dest, sub)
  return sub
}

export function unsubscribeSession(sessionId) {
  const dest = '/topic/session/' + sessionId
  const sub = subs.get(dest)
  if (sub) {
    try {
      sub.unsubscribe()
    } catch (e) {
      /* ignore */
    }
    subs.delete(dest)
  }
}

/** 发送。dto: { sessionId, content, msgType? }；返回 false 表示未连接 */
export function sendChat(dto) {
  if (!client || !client.connected) return false
  client.publish({
    destination: '/app/chat/send',
    body: JSON.stringify({ msgType: 'TEXT', ...dto })
  })
  return true
}

export function disconnectChat() {
  teardown()
  lastArgs = null
  errorCb = null
  emit('disconnected')
}

function scheduleReconnect() {
  if (!lastArgs || !enabled || timer) return
  retry += 1
  const delay = Math.min(1000 * Math.pow(2, retry - 1), MAX_DELAY)
  emit('reconnecting')
  timer = setTimeout(() => {
    timer = null
    connectChat(lastArgs)
  }, delay)
}

// 回到前台时若已断开，立即重连（不再等退避计时器）
if (typeof document !== 'undefined') {
  document.addEventListener('visibilitychange', () => {
    if (document.visibilityState === 'visible' && lastArgs && enabled && !isChatWsConnected()) {
      if (timer) {
        clearTimeout(timer)
        timer = null
      }
      connectChat(lastArgs)
    }
  })
}
