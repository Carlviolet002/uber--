<template>
  <!-- 神抢手秒杀弹层：横滑商品选择 + 详情/实时库存 + 立即抢购（真实秒杀：受理中→落单→查看订单） -->
  <van-popup v-model:show="show" position="bottom" round :style="{ maxWidth: '750px', margin: '0 auto' }" class="flash-popup">
    <div class="flash-popup__head">
      <span class="flash-popup__title">神抢手 · 限时秒杀</span>
      <span class="flash-popup__countdown">{{ countdownText }}</span>
      <van-icon name="cross" class="flash-popup__close" @click="show = false" />
    </div>

    <!-- 横滑商品选择 -->
    <div v-if="items.length" class="flash-popup__tabs">
      <div
        v-for="f in items"
        :key="f.id"
        class="flash-tab"
        :class="{ on: activeId === f.id }"
        @click="selectItem(f)"
      >
        <span class="flash-tab__price">¥{{ f.price }}</span>
        <span class="flash-tab__name">{{ f.name }}</span>
      </div>
    </div>
    <van-empty v-else description="暂无进行中的秒杀活动" />

    <!-- 当前商品详情 -->
    <div v-if="detail" class="flash-popup__body">
      <div class="flash-detail__hero" :style="{ background: 'linear-gradient(135deg,' + detail.colors[0] + ',' + detail.colors[1] + ')' }">
        <span class="flash-detail__emoji">{{ detail.emoji }}</span>
        <span v-if="detail.grabbed" class="flash-detail__got">已抢到</span>
      </div>
      <div class="flash-detail__info">
        <div class="flash-detail__name">{{ detail.name }}</div>
        <div class="flash-detail__price-row">
          <span class="flash-detail__price">¥{{ detail.price }}</span>
          <span v-if="detail.originPrice" class="flash-detail__origin">¥{{ detail.originPrice }}</span>
          <span class="flash-detail__tag">限时秒杀</span>
        </div>
        <!-- 实时库存进度条（WS 推送驱动） -->
        <div class="flash-detail__stock-row">
          <div class="flash-detail__bar">
            <div class="flash-detail__bar-inner" :style="{ width: stockPercent + '%' }"></div>
          </div>
          <span class="flash-detail__stock-text">已抢 {{ detail.sold }} 份 / 剩 {{ detail.stock }} 份</span>
        </div>
      </div>

      <div class="flash-popup__actions">
        <template v-if="!detail.grabbed">
          <van-button
            round
            block
            color="linear-gradient(135deg, #ff6b6b, #ff5000)"
            :loading="grabbing"
            @click="onGrab"
          >
            立即抢购 ¥{{ detail.price }}
          </van-button>
          <div v-if="pendingResult" class="flash-tip">抢购受理中，正在为您生成订单…</div>
        </template>
        <template v-else>
          <van-button
            v-if="orderNo"
            round
            block
            color="linear-gradient(135deg, #ffc300, #ffb300)"
            @click="onViewOrder"
          >
            抢购成功 · 查看订单
          </van-button>
          <van-button v-else round block color="#999" disabled>已抢到</van-button>
        </template>
      </div>
    </div>
  </van-popup>
</template>

<script setup>
// 秒杀弹层：拉取进行中活动项 → WS 实时库存 → 真实抢购（快路径受理，异步落单后推送结果）
import { ref, computed, watch, onBeforeUnmount } from 'vue'
import { showToast, showSuccessToast } from 'vant'
import api from '../../api'
import { useLock } from '../../composables/useLock'
import { useRouter } from 'vue-router'
import {
  connectFlashWs,
  subscribeFlashItem,
  unsubscribeFlashItem,
  onFlashStock,
  onFlashResult,
  disconnectFlashWs
} from '../../composables/useFlashWs'

const router = useRouter()
const { locked: grabbing, run } = useLock()

const props = defineProps({
  activityId: { type: [Number, String], default: null }
})

const show = defineModel({ type: Boolean, default: false })

const EMOJIS = ['🍔', '🍗', '🧋', '🍰', '🍜', '🍱', '🍕', '🥤', '🍣', '🍛']
const GRADS = [
  ['#FFE082', '#FFA726'], ['#B3E5FC', '#4FC3F7'], ['#FFCDD2', '#EF9A9A'],
  ['#DCEDC8', '#AED581'], ['#F8BBD0', '#F06292'], ['#C5CAE9', '#7986CB'],
  ['#FFE0B2', '#FFB74D'], ['#D1C4E9', '#9575CD'], ['#B2EBF2', '#4DD0E1'],
  ['#FFCCBC', '#FF8A65']
]

const items = ref([])
const detail = ref(null)
const activeId = ref(0)
const orderNo = ref('')
const pendingResult = ref(false)
const remain = ref(600)
let timer = null
let pollTimer = null
let resultOff = null
let stockOff = null

const countdownText = computed(() => {
  const m = String(Math.floor(remain.value / 60)).padStart(2, '0')
  const s = String(remain.value % 60).padStart(2, '0')
  return m + ':' + s
})

function mapFlash(it, i) {
  return {
    id: it.id,
    name: it.dishName || '秒杀菜品',
    price: it.flashPrice,
    originPrice: it.originPrice,
    stock: it.stock == null ? 0 : it.stock,
    sold: it.sold == null ? 0 : it.sold,
    total: it.total == null ? 0 : it.total,
    limit: it.perLimit || 1,
    shopId: it.shopId,
    status: it.status,
    emoji: EMOJIS[i % EMOJIS.length],
    colors: GRADS[i % GRADS.length]
  }
}

const stockPercent = computed(() => {
  if (!detail.value) return 0
  const total = detail.value.stock + detail.value.sold
  if (total <= 0) return 0
  return Math.min(100, Math.round((detail.value.sold / total) * 100))
})

// 订阅库存实时刷新（WS 推送 → 更新对应商品）
function ensureStockListener() {
  if (stockOff) return
  stockOff = onFlashStock((itemId, stock) => {
    const f = items.value.find((x) => x.id === itemId)
    if (f) {
      f.stock = stock
      f.sold = Math.max(0, (f.total || 0) - stock) // 静态菜单无 sold，用 total-stock 反推
    }
    if (detail.value && detail.value.id === itemId) {
      detail.value.stock = stock
      detail.value.sold = Math.max(0, (detail.value.total || 0) - stock)
    }
  })
}

// 监听抢购结果推送（WS；失败则轮询兜底）
function ensureResultListener() {
  if (resultOff) return
  resultOff = onFlashResult((res) => {
    if (detail.value && res.itemId === detail.value.id) {
      handleResult(res)
    }
  })
}

const selectItem = async (f) => {
  activeId.value = f.id
  detail.value = { ...f }
  orderNo.value = ''
  pendingResult.value = false
  subscribeFlashItem(f.id)
}

async function loadItems() {
  const actId = props.activityId
  if (!actId) return
  try {
    // 动静分离：菜单走静态接口（CDN 可缓存），库存由 WS 订阅即推实时纠正
    const list = (await api.flashMenu(actId)) || []
    items.value = list.map((it, i) => {
      const m = mapFlash(it, i)
      m.stock = m.total            // 乐观占位，等 WS 订阅即推纠正
      m.sold = 0
      return m
    })
    if (items.value.length && !detail.value) {
      await selectItem(items.value[0])
    }
  } catch (e) {
    // 接口异常：保持空列表，弹层内展示空态
  }
}

function genKey() {
  if (window.crypto && window.crypto.randomUUID) return window.crypto.randomUUID()
  return 'fk-' + Date.now() + '-' + Math.floor(Math.random() * 1e6)
}

// 轮询兜底：WS 不可用时每 800ms 查一次结果，最多 ~12s
function pollResult(key) {
  let times = 0
  pollTimer = setInterval(async () => {
    times += 1
    try {
      const r = await api.flashGrabResult(key)
      if (r && r.status && r.status !== 'pending') {
        clearInterval(pollTimer)
        pollTimer = null
        handleResult(r)
        return
      }
    } catch (e) {
      /* 忽略单轮失败 */
    }
    if (times >= 15) {
      clearInterval(pollTimer)
      pollTimer = null
      if (pendingResult.value) {
        pendingResult.value = false
        showToast('抢购处理较慢，请稍后在「我的订单」查看')
      }
    }
  }, 800)
}

function handleResult(res) {
  if (!detail.value || res.itemId !== detail.value.id) return
  if (pollTimer) {
    clearInterval(pollTimer)
    pollTimer = null
  }
  pendingResult.value = false
  if (res.status === 'success') {
    detail.value.grabbed = true
    orderNo.value = res.orderNo || ''
    showSuccessToast('抢购成功，已生成订单')
  } else {
    // 失败（售罄/限购/未开启）：刷新库存并提示
    if (res.message) showToast(res.message)
    loadItems()
  }
}

const onGrab = () => {
  run(async () => {
    if (!detail.value) return
    if (detail.value.stock <= 0) {
      showToast('手慢了，已抢光')
      return
    }
    const key = genKey()
    try {
      const r = await api.flashGrab({ activityItemId: detail.value.id, num: 1, idempotentKey: key })
      if (r && r.remaining != null) {
        detail.value.stock = r.remaining
      }
      pendingResult.value = true
      // 优先等 WS 推送；同时启动轮询兜底
      pollResult(key)
    } catch (e) {
      showToast('抢购失败，请重试')
    }
  })
}

const onViewOrder = () => {
  show.value = false
  if (orderNo.value) {
    router.push('/user/order/' + orderNo.value)
  }
}

watch(show, (v) => {
  if (v) {
    remain.value = 600
    if (timer) clearInterval(timer)
    timer = setInterval(() => {
      remain.value = remain.value > 0 ? remain.value - 1 : 0
    }, 1000)
    connectFlashWs()
    ensureStockListener()
    ensureResultListener()
    loadItems()
  } else {
    if (timer) {
      clearInterval(timer)
      timer = null
    }
    if (pollTimer) {
      clearInterval(pollTimer)
      pollTimer = null
    }
    if (detail.value) unsubscribeFlashItem(detail.value.id)
    // 弹层关闭不强制断 WS（用户端可能其他页面复用），仅清理本弹层订阅与监听
    if (stockOff) {
      stockOff()
      stockOff = null
    }
    if (resultOff) {
      resultOff()
      resultOff = null
    }
    detail.value = null
    activeId.value = 0
  }
})

onBeforeUnmount(() => {
  if (timer) clearInterval(timer)
  if (pollTimer) clearInterval(pollTimer)
  if (stockOff) stockOff()
  if (resultOff) resultOff()
  disconnectFlashWs()
})
</script>

<style scoped>
.flash-popup {
  border-radius: 20px 20px 0 0;
  padding-bottom: calc(16px + env(safe-area-inset-bottom));
}
.flash-popup__head {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 16px 16px 8px;
}
.flash-popup__title {
  font-size: 17px;
  font-weight: 700;
  color: #333;
}
.flash-popup__countdown {
  font-size: 12px;
  font-weight: 700;
  color: #ff5000;
  font-variant-numeric: tabular-nums;
}
.flash-popup__close {
  margin-left: auto;
  color: var(--mt-text-3);
  font-size: 18px;
}
.flash-popup__tabs {
  display: flex;
  gap: 8px;
  overflow-x: auto;
  padding: 4px 16px 10px;
  scrollbar-width: none;
}
.flash-popup__tabs::-webkit-scrollbar {
  display: none;
}
.flash-tab {
  flex-shrink: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
  background: var(--mt-bg);
  border: 1px solid transparent;
  border-radius: 10px;
  padding: 6px 10px;
  cursor: pointer;
}
.flash-tab.on {
  border-color: #ff5000;
  background: #fff7f2;
}
.flash-tab__price {
  font-size: 14px;
  font-weight: 800;
  color: #ff5000;
}
.flash-tab__name {
  font-size: 10px;
  color: var(--mt-text-2);
  max-width: 90px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.flash-popup__body {
  padding: 0 16px;
}
.flash-detail__hero {
  height: 130px;
  border-radius: 14px;
  display: flex;
  align-items: center;
  justify-content: center;
  position: relative;
}
.flash-detail__emoji {
  font-size: 64px;
}
.flash-detail__got {
  position: absolute;
  right: 10px;
  top: 10px;
  font-size: 11px;
  font-weight: 700;
  color: #fff;
  background: rgba(0, 0, 0, 0.45);
  border-radius: 10px;
  padding: 2px 8px;
}
.flash-detail__info {
  margin-top: 10px;
}
.flash-detail__name {
  font-size: 15px;
  font-weight: 700;
  color: #333;
  line-height: 1.4;
}
.flash-detail__price-row {
  margin-top: 6px;
  display: flex;
  align-items: baseline;
  gap: 8px;
}
.flash-detail__price {
  font-size: 24px;
  font-weight: 800;
  color: #ff5000;
}
.flash-detail__origin {
  font-size: 12px;
  color: var(--mt-text-3);
  text-decoration: line-through;
}
.flash-detail__tag {
  font-size: 10px;
  color: #ff5000;
  border: 1px solid #ff5000;
  border-radius: 4px;
  padding: 0 5px;
}
.flash-detail__stock-row {
  margin-top: 10px;
  display: flex;
  align-items: center;
  gap: 10px;
}
.flash-detail__bar {
  flex: 1;
  height: 8px;
  background: #ffe8e8;
  border-radius: 4px;
  overflow: hidden;
}
.flash-detail__bar-inner {
  height: 100%;
  background: linear-gradient(90deg, #ff6b6b, #ff5000);
  border-radius: 4px;
  transition: width 0.3s ease;
}
.flash-detail__stock-text {
  flex-shrink: 0;
  font-size: 11px;
  color: var(--mt-text-3);
}
.flash-popup__actions {
  margin-top: 16px;
}
.flash-tip {
  margin-top: 10px;
  text-align: center;
  font-size: 12px;
  color: #ff5000;
}
</style>
