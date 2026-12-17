<template>
  <!-- 全屏聊天室（三端复用）：ensure 已在 ChatList / 入口完成，这里按 sessionId 拉历史 + 订阅 + 收发。
       用户端由 UserLayout 的 meta.hideTabbar 隐藏底部 4 Tab。 -->
  <div class="chat-room">
    <van-nav-bar :title="title" left-arrow fixed placeholder @click-left="onBack" />
    <div v-if="connTip" class="conn-tip">{{ connTip }}</div>
    <div ref="scroller" class="msgs">
      <div v-if="hasMore" class="more" @click="loadMore">加载更早消息</div>
      <div v-for="m in messages" :key="m.id" class="msg" :class="isMine(m) ? 'mine' : 'theirs'">
        <div v-if="!isMine(m)" class="sender-tag">{{ roleTag(m.senderRole) }}</div>
        <div class="bubble">{{ m.content }}</div>
        <div class="meta">{{ fmt(m.createTime) }}</div>
      </div>
      <div v-if="messages.length === 0" class="empty">还没有消息，打个招呼吧～</div>
    </div>
    <div class="input-bar">
      <van-field v-model="draft" placeholder="输入消息…" @keyup.enter="onSend" />
      <van-button type="primary" round :disabled="!draft.trim()" @click="onSend">发送</van-button>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onBeforeUnmount, nextTick } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { showToast } from 'vant'
import { chatMessages, chatReadAll, chatSessionInfo } from '@/api'
import { chatRoleOf, resolveChatIdentity, chatParams } from '@/composables/useChatIdentity'
import { useUserStore } from '@/stores/user'
import { useChatStore } from '@/stores/chat'
import {
  connectChat,
  disconnectChat,
  subscribeSession,
  unsubscribeSession,
  sendChat,
  onChatWsState,
  setChatWsEnabled,
  isChatWsConnected
} from '@/composables/useChatWs'
import { mockMessages, mockAutoReply } from '@/mock/chatMock'

defineOptions({ name: 'ChatRoom' })

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const chatStore = useChatStore()

const role = chatRoleOf(route.path)
const prefix = '/' + route.path.split('/')[1]
// sessionId 已是 19 位雪花 ID，超出 JS 安全整数范围，全程按字符串处理（不做 Number 转换）
const sessionId = computed(() => String(route.params.sessionId || ''))
// 标题按角色：用户/骑手显示店铺名，商家显示订单号；未取到时回退通用标题
const title = ref('订单沟通群')
const loadTitle = async () => {
  try {
    const info = await chatSessionInfo(sessionId.value, chatParams(identity.value))
    if (!info) return
    if (role === 'SHOP') {
      if (info.orderNo) title.value = '订单 ' + info.orderNo
    } else if (info.shopName) {
      title.value = info.shopName
    } else if (info.orderNo) {
      title.value = '订单 ' + info.orderNo
    }
  } catch (e) {
    // 保持默认标题
  }
}

const identity = ref({ role, peerId: null })
const messages = ref([])
const draft = ref('')
const scroller = ref(null)
const mockMode = ref(false)
const connState = ref('')
const hasMore = ref(false)
let pollTimer = null
let offState = null
let seq = 100000

// 群聊中 USER/SHOP/RIDER 的 id 可能撞号，必须用 senderRole + senderId 联合判定「我」
const myId = computed(() =>
  identity.value.peerId != null ? identity.value.peerId : Number(userStore.userInfo.userId)
)
const isMine = (m) =>
  (m.senderRole || 'USER') === role && Number(m.senderId) === myId.value
const roleTag = (r) => (r === 'RIDER' ? '骑手' : r === 'SHOP' ? '商家' : '用户')
const fmt = (t) => (t ? String(t).slice(5, 16).replace('T', ' ') : '')

// 雪花 ID 是 19 位数字串，Number() 会丢精度。按「先比长度、再比字典序」比较，
// 等价于无前导零的十进制数值比较，可安全兼容历史自增 ID（短）与雪花 ID（19 位）。
const cmpId = (a, b) => {
  const x = String(a ?? '')
  const y = String(b ?? '')
  if (x.length !== y.length) return x.length - y.length
  return x < y ? -1 : x > y ? 1 : 0
}

const connTip = computed(() => {
  if (mockMode.value) return '演示模式（聊天服务未连接），消息仅本地展示'
  if (connState.value === 'connecting') return '正在连接…'
  if (connState.value === 'reconnecting') return '连接断开，正在重连…'
  if (connState.value === 'error') return '连接异常，已切换为轮询'
  return ''
})

const scrollBottom = () =>
  nextTick(() => {
    const el = scroller.value
    if (el) el.scrollTop = el.scrollHeight
  })

const loadHistory = async (cursor) => {
  try {
    const extra = cursor ? { cursor, limit: 30 } : { limit: 30 }
    const data = await chatMessages(sessionId.value, chatParams(identity.value, extra))
    const list = Array.isArray(data) ? data : []
    if (cursor) messages.value = [...list, ...messages.value]
    else messages.value = list
    hasMore.value = list.length >= 30
    mockMode.value = false
    // real 恢复（例如服务后来起来了）→ 重新允许 WS，避免 mock 分支把全局连接永久关掉
    setChatWsEnabled(true)
  } catch (e) {
    if (!cursor && import.meta.env.VITE_CHAT_DEMO === 'true') {
      messages.value = mockMessages(sessionId.value)
      mockMode.value = true
      setChatWsEnabled(false)
    } else if (!cursor) {
      setChatWsEnabled(true)
      showToast('暂时无法加载聊天记录，正在重连')
    }
  }
}

const loadMore = async () => {
  const first = messages.value[0]
  if (first && first.id) await loadHistory(first.id)
}

const markRead = async () => {
  if (mockMode.value) return
  try {
    await chatReadAll(sessionId.value, chatParams(identity.value))
  } catch (e) {
    /* silent */
  }
  chatStore.refreshUnread(role)
}

const onIncoming = (m) => {
  if (String(m.sessionId) !== sessionId.value) return
  if (messages.value.some((x) => String(x.id) === String(m.id))) return
  messages.value.push(m)
  messages.value.sort((a, b) => cmpId(a.id, b.id))
  scrollBottom()
  markRead()
}

const onSend = () => {
  const text = draft.value.trim()
  if (!text) return

  if (mockMode.value) {
    messages.value.push({
      id: ++seq,
      sessionId: sessionId.value,
      senderId: myId.value,
      msgType: 'TEXT',
      content: text,
      createTime: new Date().toISOString()
    })
    draft.value = ''
    scrollBottom()
    setTimeout(() => {
      messages.value.push({
        id: ++seq,
        sessionId: sessionId.value,
        senderId: -1,
        msgType: 'TEXT',
        content: mockAutoReply(text),
        createTime: new Date().toISOString()
      })
      scrollBottom()
    }, 600)
    return
  }

  // 不做乐观插入：后端落库后会广播一条，等广播回来追加即可，天然不重复
  if (!sendChat({ sessionId: sessionId.value, content: text })) {
    showToast('连接中，请稍候再发')
    return
  }
  draft.value = ''
}

// 订阅恢复后从最新一页回溯到断线前游标，同时保留重连期间收到的实时消息。
let syncing = false
const syncMissed = async () => {
  if (syncing || mockMode.value) return
  syncing = true
  const id = sessionId.value
  const last = messages.value.at(-1)?.id
  const missed = new Map()
  let cursor
  try {
    for (;;) {
      const params = cursor ? {limit:30,cursor} : {limit:30}
      const page = await chatMessages(id, chatParams(identity.value, params))
      if (sessionId.value !== id || !Array.isArray(page) || !page.length) break
      for (const m of page) missed.set(String(m.id),m)
      const oldest = page[0].id
      if (!last || page.length<30 || cmpId(oldest,last)<=0 || (cursor && cmpId(oldest,cursor)>=0)) break
      cursor=oldest
    }
    if (sessionId.value !== id) return
    for(const m of messages.value) missed.set(String(m.id),m)
    if (missed.size>messages.value.length) {
      messages.value=[...missed.values()].sort((a,b)=>cmpId(a.id,b.id))
      scrollBottom()
      markRead()
    }
  } catch {
    // 下次轮询重新获取，保留已显示的真实消息。
  } finally { syncing=false }
}

const startPolling = () => {
  if (pollTimer || mockMode.value) return
  pollTimer = setInterval(async () => {
    if (!isChatWsConnected()) await syncMissed()
  }, 3000)
}

const onBack = () => router.push(prefix + '/chat')

onMounted(async () => {
  identity.value = await resolveChatIdentity(role)
  await loadTitle()
  await loadHistory()
  await markRead()
  scrollBottom()

  offState = onChatWsState((state) => {
    connState.value = state
    if (state === 'connected') {
      subscribeSession(sessionId.value, onIncoming)
      syncMissed()
    }
  })

  if (!mockMode.value) {
    connectChat({
      role: identity.value.role,
      peerId: identity.value.peerId,
      onError: (msg) => showToast(msg)
    })
    startPolling()
  }
})

onBeforeUnmount(() => {
  unsubscribeSession(sessionId.value)
  if (offState) offState()
  disconnectChat()
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
})
</script>

<style scoped>
.chat-room {
  display: flex;
  flex-direction: column;
  height: 100dvh;
  max-width: 750px;
  margin: 0 auto;
  background: #f5f5f5;
}
.conn-tip {
  padding: 6px 12px;
  font-size: 12px;
  color: #b8860b;
  background: #fffbe6;
  text-align: center;
}
.msgs {
  flex: 1;
  overflow-y: auto;
  padding: 12px;
}
.more,
.empty {
  text-align: center;
  font-size: 12px;
  color: #999;
  padding: 10px;
}
.more {
  cursor: pointer;
  color: #576b95;
}
.msg {
  display: flex;
  flex-direction: column;
  margin-bottom: 14px;
}
.msg.mine {
  align-items: flex-end;
}
.msg.theirs {
  align-items: flex-start;
}
.bubble {
  max-width: 72%;
  padding: 10px 14px;
  border-radius: 14px;
  background: #fff;
  font-size: 14px;
  line-height: 1.5;
  word-break: break-all;
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.04);
}
.mine .bubble {
  background: #ffe082;
}
.meta {
  margin-top: 4px;
  font-size: 10px;
  color: #b2b2b2;
}
.input-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 12px;
  background: #fff;
  border-top: 1px solid #eee;
}
.input-bar :deep(.van-field) {
  flex: 1;
  background: #f5f5f5;
  border-radius: 20px;
  padding: 6px 14px;
}
.input-bar :deep(.van-button) {
  flex-shrink: 0;
  padding: 0 18px;
}
</style>
