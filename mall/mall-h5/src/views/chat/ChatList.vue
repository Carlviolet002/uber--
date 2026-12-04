<template>
  <!-- 订单群聊列表（三端复用）：一单一群，USER/SHOP/RIDER 同群。
       承担「从订单进入」的会话解析：带 orderNo 时先 ensure 再直接进房。 -->
  <div class="chat-list" :class="{ embedded }">
    <!-- embedded：内嵌进商家端「消息中心」第 3 个 Tab 时不再重复渲染导航栏 -->
    <van-nav-bar v-if="!embedded" :title="title" left-arrow fixed placeholder @click-left="router.back()" />
    <div v-if="loading" class="tip">加载中…</div>
    <van-empty v-else-if="sessions.length === 0" description="暂无会话，可从订单详情发起聊天" />
    <div v-else class="list">
      <div v-for="s in sessions" :key="s.sessionId" class="item" @click="open(s)">
        <div class="avatar">💬</div>
        <div class="body">
          <div class="row">
            <span class="name">{{ nameOf(s) }}</span>
            <span class="time">{{ fmt(s.lastTime) }}</span>
          </div>
          <div class="row2">
            <span class="last">{{ s.lastMsg || '暂无消息' }}</span>
            <van-badge v-if="s.unread > 0" :content="s.unread > 99 ? '99+' : s.unread" />
          </div>
          <div v-if="s.orderNo" class="order">订单 {{ s.orderNo }}</div>
        </div>
      </div>
    </div>
    <div v-if="mockMode" class="mock-tip">当前为演示数据（聊天服务未连接）</div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { showToast } from 'vant'
import { chatEnsure, chatSessions } from '@/api'
import { chatRoleOf, resolveChatIdentity, chatParams } from '@/composables/useChatIdentity'
import { mockSessions } from '@/mock/chatMock'
import { useChatStore } from '@/stores/chat'

defineOptions({ name: 'ChatList' })

defineProps({ embedded: { type: Boolean, default: false } })

const route = useRoute()
const router = useRouter()
const chatStore = useChatStore()

const role = chatRoleOf(route.path)
const prefix = '/' + route.path.split('/')[1]
const title = role === 'SHOP' ? '在线聊天' : '我的消息'

const sessions = ref([])
const loading = ref(true)
const mockMode = ref(false)
let identity = { role, peerId: null }

const fmt = (t) => (t ? String(t).slice(5, 16).replace('T', ' ') : '')

// 一单一群：用户/骑手显示店铺名，商家显示订单号（与聊天室标题规则一致）。
const nameOf = (s) => {
  if (role === 'SHOP') {
    return s.orderNo ? '订单 ' + s.orderNo : '会话' + s.sessionId
  }
  if (s.shopName) return s.shopName
  if (s.orderNo) return '订单 ' + s.orderNo
  return '会话' + s.sessionId
}

const open = (s) => router.push(prefix + '/chat/' + s.sessionId)

const loadSessions = async () => {
  loading.value = true
  try {
    const data = await chatSessions(chatParams(identity))
    sessions.value = Array.isArray(data) ? data : (data && data.records) || []
    mockMode.value = false
  } catch (e) {
    // real 接口不可用（mock 模式 / 服务未起）→ 静默降级演示数据
    sessions.value = mockSessions(role)
    mockMode.value = true
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  identity = await resolveChatIdentity(role)
  chatStore.refreshUnread(role)

  // 从订单详情进入：先解析/创建订单群，拿到 sessionId 后直接进聊天室
  const { orderNo } = route.query
  if (orderNo) {
    try {
      const s = await chatEnsure({
        orderNo: String(orderNo),
        ...chatParams(identity)
      })
      if (s && s.sessionId) {
        router.replace(prefix + '/chat/' + s.sessionId)
        return
      }
    } catch (e) {
      showToast('发起会话失败：' + (e.message || '请确认订单存在且已登录'))
    }
  }
  await loadSessions()
})
</script>

<style scoped>
.chat-list {
  max-width: 750px;
  margin: 0 auto;
  min-height: 100vh;
  background: #f7f8fa;
}
.chat-list.embedded {
  min-height: auto;
  background: transparent;
}
.tip,
.mock-tip {
  padding: 12px;
  text-align: center;
  font-size: 12px;
  color: #999;
}
.mock-tip {
  color: #b8860b;
  background: #fffbe6;
}
.item {
  display: flex;
  align-items: center;
  padding: 12px;
  margin: 8px 12px;
  background: #fff;
  border-radius: 12px;
  cursor: pointer;
}
.avatar {
  width: 44px;
  height: 44px;
  border-radius: 12px;
  background: #fff3cc;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 22px;
  flex-shrink: 0;
}
.body {
  flex: 1;
  min-width: 0;
  margin-left: 12px;
}
.row,
.row2 {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.name {
  font-size: 14px;
  font-weight: 600;
  color: #222;
}
.time {
  font-size: 11px;
  color: #c8c9cc;
  flex-shrink: 0;
}
.last {
  margin-top: 4px;
  font-size: 12px;
  color: #999;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.order {
  margin-top: 4px;
  font-size: 11px;
  color: #b2b2b2;
}
</style>
