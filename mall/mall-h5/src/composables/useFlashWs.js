// 神抢手结果 WebSocket：心跳 + 指数退避重连 + 页面卸载清理
// WS 只作加速通知；会话表是进程内 static，多实例必丢，前端必须保留轮询兜底
import { ref, onBeforeUnmount } from 'vue'

export function useFlashWs(onResult) {
  const connected = ref(false)
  const lastMsg = ref(null)
  let ws = null
  let heartbeat = null
  let retry = 0
  let closed = false
  let reconnectTimer = null

  const connect = () => {
    const token = localStorage.getItem('token')
    if (!token || closed) return
    const proto = location.protocol === 'https:' ? 'wss' : 'ws'
    const base = import.meta.env.VITE_WS_BASE || `${proto}://${location.host}`
    try {
      ws = new WebSocket(`${base}/ws/order?token=${encodeURIComponent(token)}`)
    } catch (e) {
      scheduleReconnect()
      return
    }
    ws.onopen = () => {
      connected.value = true
      retry = 0
      clearInterval(heartbeat)
      heartbeat = setInterval(() => {
        if (ws && ws.readyState === 1) ws.send('ping')
      }, 25000)
    }
    ws.onmessage = (e) => {
      try {
        const msg = JSON.parse(e.data)
        if (msg && msg.type === 'FLASH_RESULT') {
          lastMsg.value = msg
          if (typeof onResult === 'function') onResult(msg)
        }
      } catch (ignored) {
        // 忽略非 JSON 心跳回包
      }
    }
    ws.onclose = () => {
      connected.value = false
      clearInterval(heartbeat)
      scheduleReconnect()
    }
    ws.onerror = () => {
      try { ws && ws.close() } catch (ignored) {}
    }
  }

  const scheduleReconnect = () => {
    if (closed) return
    retry += 1
    const delay = Math.min(10000, 1000 * Math.pow(2, retry))
    clearTimeout(reconnectTimer)
    reconnectTimer = setTimeout(connect, delay)
  }

  const close = () => {
    closed = true
    clearTimeout(reconnectTimer)
    clearInterval(heartbeat)
    if (ws) {
      try { ws.close() } catch (ignored) {}
      ws = null
    }
  }

  onBeforeUnmount(close)
  return { connected, lastMsg, connect, close }
}
