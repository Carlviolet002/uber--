<template>
  <!-- 管理端 · 神抢手运营：活动生命周期 + 报名项审核 + 库存对账 -->
  <div class="page">
    <div class="bar">
      <div class="bar-title">神抢手活动</div>
      <div class="bar-actions">
        <el-button type="success" size="small" @click="onReconcile">库存对账</el-button>
        <el-button type="primary" size="small" @click="openCreate">新建活动</el-button>
      </div>
    </div>

    <el-skeleton v-if="loading" :rows="6" style="padding: 16px" />
    <el-empty v-else-if="activities.length === 0" description="暂无活动" />

    <el-card v-for="a in activities" :key="a.id" class="act" shadow="never">
      <div class="act-head">
        <div class="act-title">{{ a.title }}</div>
        <el-tag :type="tagType(a.status)" size="small">{{ statusText(a.status) }}</el-tag>
      </div>
      <div class="act-meta">
        <span v-if="a.startTime">开始：{{ a.startTime }}</span>
        <span v-if="a.endTime">结束：{{ a.endTime }}</span>
      </div>
      <div class="act-actions">
        <el-button v-if="a.status === 0" size="small" type="primary" @click="doPublish(a)">发布</el-button>
        <el-button v-if="a.status === 1" size="small" type="success" @click="doOpen(a)">开启（预热库存）</el-button>
        <el-button v-if="a.status === 2" size="small" type="warning" @click="doClose(a)">关闭</el-button>
        <el-button v-if="a.status === 3" size="small" type="info" @click="doSettle(a)">结算</el-button>
        <el-button size="small" @click="openItems(a)">报名项 / 审核</el-button>
      </div>
    </el-card>

    <!-- 新建活动 -->
    <el-dialog v-model="createVisible" title="新建神抢手活动" width="420px">
      <el-form :model="form" label-width="80px">
        <el-form-item label="活动标题" required>
          <el-input v-model="form.title" placeholder="如 双11 神抢手" />
        </el-form-item>
        <el-form-item label="开始时间">
          <el-date-picker
            v-model="form.startTime"
            type="datetime"
            placeholder="可选"
            value-format="YYYY-MM-DDTHH:mm:ss"
            style="width: 100%"
          />
        </el-form-item>
        <el-form-item label="结束时间">
          <el-date-picker
            v-model="form.endTime"
            type="datetime"
            placeholder="可选"
            value-format="YYYY-MM-DDTHH:mm:ss"
            style="width: 100%"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="creating" @click="onCreate">创建</el-button>
      </template>
    </el-dialog>

    <!-- 报名项 / 审核 -->
    <el-dialog v-model="itemsVisible" :title="'报名项 · ' + currentTitle" width="640px">
      <el-table :data="items" size="small" border>
        <el-table-column prop="dishName" label="菜品" min-width="120" />
        <el-table-column label="原价" width="80">
          <template #default="{ row }">¥{{ row.originPrice }}</template>
        </el-table-column>
        <el-table-column label="秒杀价" width="80">
          <template #default="{ row }">¥{{ row.flashPrice }}</template>
        </el-table-column>
        <el-table-column label="库存/已售" width="100">
          <template #default="{ row }">{{ row.stock ?? 0 }} / {{ row.sold ?? 0 }}</template>
        </el-table-column>
        <el-table-column label="限购" width="60" prop="perLimit" />
        <el-table-column label="状态" width="80">
          <template #default="{ row }">
            <el-tag :type="itemTagType(row.status)" size="small">{{ itemStatusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120">
          <template #default="{ row }">
            <el-button v-if="row.status === 0" size="small" type="success" @click="audit(row, true)">通过</el-button>
            <el-button v-if="row.status === 0" size="small" type="danger" @click="audit(row, false)">拒绝</el-button>
            <span v-else class="muted">—</span>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>
  </div>
</template>

<script setup>
// 管理端神抢手：活动生命周期（草稿→发布→开启→关闭→结算）+ 报名项审核 + 库存对账
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import api from '../../api'

const activities = ref([])
const items = ref([])
const loading = ref(false)
const creating = ref(false)
const createVisible = ref(false)
const itemsVisible = ref(false)
const currentTitle = ref('')
const form = ref({ title: '', startTime: '', endTime: '' })

const statusText = (s) => ({ 0: '草稿', 1: '已发布', 2: '进行中', 3: '已关闭', 4: '已结算' }[s] || '未知')
const tagType = (s) => ({ 0: 'info', 1: 'warning', 2: 'success', 3: 'danger', 4: '' }[s] || 'info')
const itemStatusText = (s) => ({ 0: '待审核', 1: '已上架', 2: '已下架' }[s] || '未知')
const itemTagType = (s) => (s === 1 ? 'success' : s === 0 ? 'warning' : 'info')

const loadActivities = async () => {
  loading.value = true
  try {
    activities.value = (await api.flashAdminActivities()) || []
  } catch (e) {
    ElMessage.error('加载活动失败')
  } finally {
    loading.value = false
  }
}

const openCreate = () => {
  form.value = { title: '', startTime: '', endTime: '' }
  createVisible.value = true
}

const onCreate = async () => {
  if (!form.value.title) {
    ElMessage.warning('请填写活动标题')
    return
  }
  creating.value = true
  try {
    await api.flashAdminCreate({
      title: form.value.title,
      startTime: form.value.startTime || null,
      endTime: form.value.endTime || null
    })
    ElMessage.success('活动已创建（草稿）')
    createVisible.value = false
    loadActivities()
  } catch (e) {
    // 错误已由拦截器处理
  } finally {
    creating.value = false
  }
}

const doPublish = async (a) => {
  try {
    await api.flashAdminPublish(a.id)
    ElMessage.success('已发布')
    loadActivities()
  } catch (e) {}
}
const doOpen = async (a) => {
  try {
    await api.flashAdminOpen(a.id)
    ElMessage.success('已开启，库存预热完成')
    loadActivities()
  } catch (e) {}
}
const doClose = async (a) => {
  try {
    await api.flashAdminClose(a.id)
    ElMessage.success('已关闭')
    loadActivities()
  } catch (e) {}
}
const doSettle = async (a) => {
  try {
    await api.flashAdminSettle(a.id)
    ElMessage.success('已结算')
    loadActivities()
  } catch (e) {}
}

const openItems = async (a) => {
  currentTitle.value = a.title
  itemsVisible.value = true
  try {
    items.value = (await api.flashAdminItems(a.id)) || []
  } catch (e) {
    ElMessage.error('加载报名项失败')
  }
}

const audit = async (row, pass) => {
  try {
    await api.flashAdminAudit(row.id, pass)
    ElMessage.success(pass ? '已通过上架' : '已拒绝下架')
    items.value = items.value.map((x) => (x.id === row.id ? { ...x, status: pass ? 1 : 2 } : x))
  } catch (e) {}
}

const onReconcile = async () => {
  try {
    await api.flashAdminReconcile()
    ElMessage.success('已触发库存对账')
  } catch (e) {}
}

onMounted(loadActivities)
</script>

<style scoped>
.page {
  padding: 16px;
}
.bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.bar-title {
  font-size: 18px;
  font-weight: 700;
}
.act {
  margin-bottom: 12px;
}
.act-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.act-title {
  font-size: 15px;
  font-weight: 600;
}
.act-meta {
  margin-top: 6px;
  font-size: 12px;
  color: #999;
  display: flex;
  gap: 16px;
}
.act-actions {
  margin-top: 10px;
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
.muted {
  color: #c0c4cc;
}
</style>
