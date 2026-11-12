<template>
  <div class="page">
    <!-- 推广收益概览（沿用原有展示） -->
    <div class="income-card">
      <div class="income-title">推广收益概览</div>
      <div class="income-row">
        <div class="income-item">
          <div class="income-value">0</div>
          <div class="income-label">推广订单（单）</div>
        </div>
        <div class="income-item">
          <div class="income-value">0</div>
          <div class="income-label">曝光（次）</div>
        </div>
        <div class="income-item">
          <div class="income-value">¥0.00</div>
          <div class="income-label">推广花费</div>
        </div>
      </div>
      <div class="income-tip">演示数据 · 待接营销服务</div>
    </div>

    <!-- 原有活动卡片（满减 / 新客立减 / 推广位） -->
    <van-skeleton v-if="loading" title :row="3" style="margin: 12px" />
    <div v-else v-for="p in promos" :key="p.id" class="promo-card">
      <div class="promo-head">
        <span class="promo-icon">{{ iconOf(p.type) }}</span>
        <div class="promo-info">
          <div class="promo-title">{{ p.title }}</div>
          <div class="promo-desc">{{ p.desc }}</div>
        </div>
        <van-tag :type="p.enabled ? 'warning' : 'default'" plain>{{ p.enabled ? p.tag : '已暂停' }}</van-tag>
      </div>
      <div class="promo-foot">
        <span class="promo-time">活动时间：{{ p.time }}</span>
        <van-switch
          :model-value="p.enabled"
          size="20px"
          active-color="#FFC300"
          @update:model-value="(v) => onToggle(p, v)"
        />
      </div>
    </div>

    <!-- ===== 神抢手：商家参与模块（新增，不改动上方原有推广内容） ===== -->
    <div class="sf-block">
      <div class="sf-head">神抢手 · 商家参与</div>

      <div class="sf-income-card">
        <div class="sf-income-row">
          <div class="sf-income-item">
            <div class="sf-income-value">{{ activities.length }}</div>
            <div class="sf-income-label">已开启活动（场）</div>
          </div>
          <div class="sf-income-item">
            <div class="sf-income-value">{{ joinedCount }}</div>
            <div class="sf-income-label">我已参与（场）</div>
          </div>
          <div class="sf-income-item">
            <div class="sf-income-value">{{ itemCount }}</div>
            <div class="sf-income-label">报名商品（个）</div>
          </div>
        </div>
        <div class="sf-income-tip">开启参与后，可在下拉菜单中选择本店套餐报名</div>
      </div>

      <van-skeleton v-if="sfLoading" title :row="3" style="margin: 12px" />
      <van-empty v-else-if="!activities.length" description="暂无已开启的神抢手活动" />

      <div v-for="a in activities" :key="a.id" class="sf-promo-card">
        <div class="sf-promo-head">
          <div class="sf-promo-info">
            <div class="sf-promo-title">{{ a.title }}</div>
            <div class="sf-promo-desc">{{ a.startAt }} ~ {{ a.endAt }}</div>
          </div>
          <van-tag :type="a.joined ? 'warning' : 'default'" plain>{{ a.joined ? '已参与' : '未参与' }}</van-tag>
        </div>

        <div class="sf-promo-foot">
          <span class="sf-promo-time">是否参与本场活动</span>
          <van-switch :model-value="a.joined" size="20px" active-color="#FFC300"
                      @update:model-value="(v) => onFlashToggle(a, v)" />
        </div>

        <!-- 已参与的报名项 -->
        <div v-if="a.joined" class="sf-joined-box">
          <div v-for="it in (myItems[a.id] || [])" :key="it.id" class="sf-joined-row">
            <span>{{ it.itemName }} · ¥{{ it.flashPrice }}（原 ¥{{ it.originPrice }}）</span>
            <van-button size="mini" plain type="danger" @click="onQuit(a, it)">退出</van-button>
          </div>
          <div v-if="!(myItems[a.id] || []).length" class="sf-empty-tip">本场暂无报名商品，请在下方添加</div>
        </div>

        <!-- 参与表单：下拉菜单选择本店套餐 -->
        <div v-if="a.joined" class="sf-apply-form">
          <div class="sf-form-title">添加参与套餐</div>
          <label class="sf-form-label">选择本店套餐 / 菜品（可自定义名称）</label>
          <select v-model="draft[a.id].dishId" class="sf-form-select" @change="onDishChange(a)">
            <option value="" disabled>请选择</option>
            <option v-for="d in dishes" :key="d.id" :value="d.id">{{ d.name }} · ¥{{ d.price }}</option>
          </select>
          <input v-model="draft[a.id].itemName" class="sf-form-input" placeholder="展示名，如：超值双人套餐" />
          <div class="sf-form-row">
            <input v-model="draft[a.id].originPrice" class="sf-form-input" placeholder="优惠前价" inputmode="decimal" />
            <input v-model="draft[a.id].flashPrice" class="sf-form-input" placeholder="优惠后价" inputmode="decimal" />
          </div>
          <input v-model="draft[a.id].stock" class="sf-form-input" placeholder="参与库存（份）" inputmode="numeric" />
          <van-button block size="small" color="#FFC300" @click="onApply(a)">提交报名</van-button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
// 推广中心：上方为原有「推广收益概览 + 满减/新客立减/推广位」静态展示（来自 shopMock）；
// 下方新增「神抢手 · 商家参与」模块：平台开启活动后商家可参与并提交本店套餐报名。
import { ref, reactive, computed, onMounted } from 'vue'
import { showToast } from 'vant'
import api from '../../api'
import { getPromotions, togglePromotion } from '../../mock/shopMock'

/* ---------- 原有推广内容 ---------- */
const loading = ref(true)
const promos = ref([])

const iconOf = (type) => {
  const map = { 'full-reduce': '🎟️', 'new-customer': '🧧', banner: '📣' }
  return map[type] || '📣'
}

const onToggle = (p, v) => {
  togglePromotion(p.id, v)
  p.enabled = v
  showToast(v ? '活动已开启' : '活动已暂停')
}

/* ---------- 神抢手商家参与模块 ---------- */
const sfLoading = ref(true)
const activities = ref([])
const myItems = ref({})
const dishes = ref([])
const draft = reactive({})
const shopId = ref(1)

const joinedCount = computed(() => activities.value.filter((a) => a.joined).length)
const itemCount = computed(() =>
  Object.values(myItems.value).reduce((n, list) => n + (list ? list.length : 0), 0))

const initDraft = (a) => {
  if (!draft[a.id]) {
    draft[a.id] = { dishId: '', itemName: '', originPrice: '', flashPrice: '', stock: '30' }
  }
}

const onDishChange = (a) => {
  const d = dishes.value.find((x) => String(x.id) === String(draft[a.id].dishId))
  if (d) {
    draft[a.id].itemName = d.name
    draft[a.id].originPrice = String(d.price)
  }
}

const loadFlash = async () => {
  sfLoading.value = true
  try {
    const list = (await api.merchantFlashActivities()) || []
    activities.value = list
    list.forEach(initDraft)
    for (const a of list) {
      if (a.joined) {
        myItems.value[a.id] = (await api.merchantFlashItems(a.id)) || []
      }
    }
  } catch (e) {
    showToast('活动加载失败')
  } finally {
    sfLoading.value = false
  }
}

const onFlashToggle = async (a, v) => {
  if (!v) {
    // 退出：下架本场全部报名项
    const list = myItems.value[a.id] || []
    for (const it of list) {
      try { await api.merchantFlashQuit(it.id) } catch (ignored) {}
    }
    myItems.value[a.id] = []
    a.joined = false
    showToast('已退出本场活动')
  } else {
    a.joined = true
    initDraft(a)
    showToast('请在下方添加参与套餐')
  }
}

const onQuit = async (a, it) => {
  try {
    await api.merchantFlashQuit(it.id)
    myItems.value[a.id] = (myItems.value[a.id] || []).filter((x) => x.id !== it.id)
    showToast('已下架该商品')
  } catch (e) {
    showToast(e?.message || '操作失败')
  }
}

const onApply = async (a) => {
  const d = draft[a.id]
  if (!d.dishId || !d.flashPrice || !d.originPrice) {
    showToast('请选择套餐并填写优惠前后价格')
    return
  }
  if (Number(d.flashPrice) >= Number(d.originPrice)) {
    showToast('优惠后价必须低于优惠前价')
    return
  }
  try {
    await api.merchantFlashApply({
      activityId: a.id,
      dishId: Number(d.dishId),
      itemName: d.itemName || '秒杀商品',
      originPrice: Number(d.originPrice),
      flashPrice: Number(d.flashPrice),
      stock: Number(d.stock) || 30
    })
    showToast('报名成功，用户端可见')
    myItems.value[a.id] = (await api.merchantFlashItems(a.id)) || []
    a.joined = true
  } catch (e) {
    showToast(e?.message || '报名失败')
  }
}

onMounted(async () => {
  // 原有推广卡片
  try {
    promos.value = await getPromotions()
  } catch (e) {
    // mock 层无网络异常，此处仅兜底
  } finally {
    loading.value = false
  }
  // 神抢手模块：解析本店 + 本店套餐下拉
  try {
    const mine = await api.shopMine()
    shopId.value = mine?.id || (Array.isArray(mine) ? mine[0]?.id : null) || 1
    dishes.value = (await api.dishes(shopId.value)) || []
  } catch (e) {
    // 商家接口不可用时保留空列表，仍可手填
  }
  loadFlash()
})
</script>

<style scoped>
.page {
  min-height: 100vh;
  padding-bottom: 70px;
}
.income-card {
  margin: 8px 12px;
  padding: 16px 14px;
  background: var(--mt-gradient, linear-gradient(135deg, #ffc300, #ffb300));
  border-radius: var(--mt-radius, 16px);
}
.income-title {
  font-size: 15px;
  font-weight: 600;
  color: #fff;
}
.income-row {
  display: flex;
  margin-top: 14px;
}
.income-item {
  flex: 1;
  text-align: center;
}
.income-value {
  font-size: 18px;
  font-weight: 700;
  color: #fff;
}
.income-label {
  margin-top: 3px;
  font-size: 11px;
  color: rgba(255, 255, 255, 0.85);
}
.income-tip {
  margin-top: 12px;
  text-align: center;
  font-size: 11px;
  color: rgba(255, 255, 255, 0.75);
}
.promo-card {
  margin: 8px 12px;
  padding: 12px 14px;
  background: #fff;
  border-radius: var(--mt-radius, 16px);
}
.promo-head {
  display: flex;
  align-items: center;
}
.promo-icon {
  font-size: 26px;
  margin-right: 10px;
}
.promo-info {
  flex: 1;
  min-width: 0;
}
.promo-title {
  font-size: 14px;
  font-weight: 600;
  color: var(--mt-text, #222);
}
.promo-desc {
  margin-top: 3px;
  font-size: 12px;
  color: var(--mt-text-3, #999);
}
.promo-foot {
  margin-top: 10px;
  padding-top: 10px;
  border-top: 1px solid #f7f8fa;
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.promo-time {
  font-size: 11px;
  color: var(--mt-text-3, #999);
}

/* ===== 神抢手商家参与模块（sf- 前缀，避免与上方推广样式冲突） ===== */
.sf-block {
  margin-top: 16px;
}
.sf-head {
  font-size: 15px;
  font-weight: 600;
  color: var(--mt-text, #222);
  margin: 4px 12px 8px;
}
.sf-income-card {
  margin: 0 12px 12px;
  padding: 16px;
  border-radius: 12px;
  background: linear-gradient(135deg, #ffd75e, #ffb300);
}
.sf-income-row {
  display: flex;
}
.sf-income-item {
  flex: 1;
  text-align: center;
}
.sf-income-value {
  font-size: 22px;
  font-weight: 500;
  color: #fff;
}
.sf-income-label {
  font-size: 12px;
  opacity: .8;
  color: #fff;
}
.sf-income-tip {
  font-size: 12px;
  opacity: .75;
  margin-top: 10px;
  color: #fff;
}
.sf-promo-card {
  margin: 12px;
  padding: 14px;
  border-radius: 12px;
  background: #fff;
}
.sf-promo-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.sf-promo-title {
  font-size: 15px;
  font-weight: 500;
}
.sf-promo-desc {
  font-size: 12px;
  color: #999;
  margin-top: 4px;
}
.sf-promo-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 12px;
}
.sf-promo-time {
  font-size: 13px;
  color: #666;
}
.sf-joined-box {
  margin-top: 12px;
  padding: 10px;
  background: #fafafa;
  border-radius: 8px;
}
.sf-joined-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 13px;
  padding: 6px 0;
}
.sf-empty-tip {
  font-size: 12px;
  color: #999;
}
.sf-apply-form {
  margin-top: 12px;
  border-top: 1px solid #f2f2f2;
  padding-top: 12px;
}
.sf-form-title {
  font-size: 13px;
  font-weight: 500;
  margin-bottom: 8px;
}
.sf-form-label {
  display: block;
  font-size: 12px;
  color: #999;
  margin-bottom: 6px;
}
.sf-form-select, .sf-form-input {
  width: 100%;
  box-sizing: border-box;
  padding: 9px 10px;
  margin-bottom: 8px;
  border: 1px solid #e5e5e5;
  border-radius: 8px;
  font-size: 13px;
  background: #fff;
}
.sf-form-row {
  display: flex;
  gap: 8px;
}
.sf-form-row .sf-form-input {
  flex: 1;
}
</style>
