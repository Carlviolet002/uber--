<template>
  <!-- 商家端 · 神抢手报名：报名真实菜品 + 真实优惠 + 真实库存；查看我的报名项；活动未开启前可改 -->
  <div class="page">
    <div class="block">
      <div class="block-title">报名新活动项</div>
      <van-cell-group inset>
        <van-field label="活动" :border="false">
          <template #input>
            <select v-model="form.activityId" class="sel">
              <option :value="null" disabled>请选择活动</option>
              <option v-for="a in activities" :key="a.id" :value="a.id">
                {{ a.title }}（{{ statusText(a.status) }}）
              </option>
            </select>
          </template>
        </van-field>
        <van-field label="菜品" :border="false">
          <template #input>
            <select v-model="form.dishId" class="sel">
              <option :value="null" disabled>请选择本店菜品</option>
              <option v-for="d in dishes" :key="d.id" :value="d.id">
                {{ d.name }}（原价 ¥{{ d.price }}）
              </option>
            </select>
          </template>
        </van-field>
        <van-field v-model="form.flashPrice" label="秒杀价" type="number" placeholder="如 9.9" :border="false" />
        <van-field v-model="form.total" label="报名库存" type="number" placeholder="真实可售数量" :border="false" />
        <van-field v-model="form.perLimit" label="单人限购" type="number" placeholder="默认 1" :border="false" />
      </van-cell-group>
      <div class="actions">
        <van-button round block type="primary" color="#FFC300" :loading="submitting" @click="onSubmit">
          提交报名
        </van-button>
      </div>
    </div>

    <div class="block">
      <div class="block-title">我的报名项</div>
      <van-skeleton v-if="loading" title :row="3" style="margin: 12px" />
      <van-empty v-else-if="items.length === 0" description="暂无报名项" />
      <van-cell-group v-else inset>
        <van-cell v-for="it in items" :key="it.id" :title="it.dishName || ('菜品#' + it.dishId)" :label="labelOf(it)">
          <template #value>
            <van-tag :type="tagType(it.status)">{{ itemStatusText(it.status) }}</van-tag>
          </template>
        </van-cell>
      </van-cell-group>
      <!-- 活动未开启前可改库存/优惠 -->
      <div v-if="editableItems.length" class="block-subtitle">活动未开启 · 可修改</div>
      <van-cell-group v-if="editableItems.length" inset>
        <van-cell v-for="it in editableItems" :key="it.id" :title="it.dishName || ('菜品#' + it.dishId)">
          <template #label>
            <div class="edit-row">
              <span>秒杀价</span>
              <input v-model="it.flashPrice" class="num" type="number" />
              <span>库存</span>
              <input v-model="it.total" class="num" type="number" />
              <span>限购</span>
              <input v-model="it.perLimit" class="num" type="number" />
              <van-button size="mini" type="primary" color="#FFC300" @click="onUpdate(it)">保存</van-button>
            </div>
          </template>
        </van-cell>
      </van-cell-group>
    </div>
  </div>
</template>

<script setup>
// 商家端神抢手：复用 shopStats 解析 shopId；报名走真实菜品校验，管理端审核后上架
import { ref, computed, onMounted } from 'vue'
import { showToast, showSuccessToast } from 'vant'
import api from '../../api'
import { useShopStatsStore } from '../../stores/shopStats'

const stats = useShopStatsStore()

const activities = ref([])
const dishes = ref([])
const items = ref([])
const loading = ref(false)
const submitting = ref(false)
const form = ref({ activityId: null, dishId: null, flashPrice: '', total: '', perLimit: 1 })

const editableItems = computed(() => items.value.filter((it) => it.activityStatus != null && it.activityStatus !== 2))

const statusText = (s) => ({ 0: '草稿', 1: '已发布', 2: '进行中', 3: '已关闭', 4: '已结算' }[s] || '未知')
const itemStatusText = (s) => ({ 0: '待审核', 1: '已上架', 2: '已下架' }[s] || '未知')
const tagType = (s) => (s === 1 ? 'success' : s === 0 ? 'warning' : 'default')

function labelOf(it) {
  return `秒杀价 ¥${it.flashPrice} · 库存 ${it.stock ?? 0}/${it.total ?? 0} · 已售 ${it.sold ?? 0}`
}

const loadAll = async () => {
  const shopId = await stats.ensureShopId()
  loading.value = true
  try {
    const [acts, ds, myItems] = await Promise.all([
      api.flashMerchantActivities(),
      api.dishes(shopId),
      api.flashMerchantItems(shopId)
    ])
    activities.value = acts || []
    dishes.value = ds || []
    // 回填活动状态，便于判断「活动未开启前可改」
    const actMap = {}
    ;(acts || []).forEach((a) => (actMap[a.id] = a.status))
    items.value = (myItems || []).map((it) => ({
      ...it,
      activityStatus: actMap[it.activityId]
    }))
  } catch (e) {
    showToast('加载失败，请重试')
  } finally {
    loading.value = false
  }
}

const onSubmit = async () => {
  const shopId = await stats.ensureShopId()
  const f = form.value
  if (!f.activityId || !f.dishId || !f.flashPrice || !f.total) {
    showToast('请完整填写报名信息')
    return
  }
  submitting.value = true
  try {
    await api.flashMerchantSignup({
      shopId,
      activityId: Number(f.activityId),
      dishId: Number(f.dishId),
      flashPrice: Number(f.flashPrice),
      total: Number(f.total),
      perLimit: Number(f.perLimit || 1)
    })
    showSuccessToast('报名成功，等待管理端审核')
    form.value = { activityId: null, dishId: null, flashPrice: '', total: '', perLimit: 1 }
    loadAll()
  } catch (e) {
    // 错误已由拦截器提示
  } finally {
    submitting.value = false
  }
}

const onUpdate = async (it) => {
  try {
    const shopId = await stats.ensureShopId()
    await api.flashMerchantUpdate({
      id: it.id,
      shopId,
      flashPrice: Number(it.flashPrice),
      total: Number(it.total),
      perLimit: Number(it.perLimit || 1)
    })
    showSuccessToast('已保存')
    loadAll()
  } catch (e) {
    // 错误已由拦截器提示
  }
}

onMounted(loadAll)
</script>

<style scoped>
.page {
  min-height: 100vh;
  padding: 12px 0 70px;
}
.block {
  margin-bottom: 16px;
}
.block-title {
  padding: 4px 16px;
  font-size: 14px;
  font-weight: 700;
  color: #333;
}
.block-subtitle {
  padding: 10px 16px 4px;
  font-size: 12px;
  color: #999;
}
.sel {
  width: 100%;
  border: none;
  background: transparent;
  font-size: 14px;
  color: #333;
  outline: none;
}
.actions {
  padding: 12px 16px 0;
}
.edit-row {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  font-size: 12px;
  color: #666;
}
.edit-row .num {
  width: 60px;
  border: 1px solid #eee;
  border-radius: 6px;
  padding: 3px 6px;
  font-size: 12px;
  outline: none;
}
</style>
