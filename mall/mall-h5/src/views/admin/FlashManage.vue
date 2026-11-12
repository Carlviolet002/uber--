<template>
  <div class="flash-manage">
    <el-card class="box-card">
      <template #header><span>创建神抢手活动</span></template>
      <el-form :inline="true" :model="form">
        <el-form-item label="活动名称">
          <el-input v-model="form.title" placeholder="神抢手 · 周三专场" style="width: 200px" />
        </el-form-item>
        <el-form-item label="开始时间">
          <el-input v-model="form.startAt" placeholder="2026-11-11T15:00:00" style="width: 200px" />
        </el-form-item>
        <el-form-item label="结束时间">
          <el-input v-model="form.endAt" placeholder="2026-11-11T17:00:00" style="width: 200px" />
        </el-form-item>
        <el-form-item label="限购">
          <el-input v-model="form.limitPerUser" placeholder="1" style="width: 80px" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="onCreate">创建（默认未开启）</el-button>
        </el-form-item>
      </el-form>
      <div class="tip">时间格式 ISO：`yyyy-MM-ddTHH:mm:ss`。创建后需点「开启」，用户端与商家端才可见。</div>
    </el-card>

    <el-card class="box-card">
      <template #header><span>活动列表</span></template>
      <el-table :data="activities" border size="small">
        <el-table-column prop="id" label="ID" width="150" />
        <el-table-column prop="title" label="活动名称" min-width="160" />
        <el-table-column prop="startAt" label="开始" min-width="160" />
        <el-table-column prop="endAt" label="结束" min-width="160" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : row.status === 2 ? 'info' : 'warning'">
              {{ statusText(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="itemCount" label="报名商品" width="100" />
        <el-table-column label="操作" width="240">
          <template #default="{ row }">
            <el-button v-if="row.status !== 1" size="small" type="success" @click="onOpen(row)">开启</el-button>
            <el-button v-else size="small" @click="onClose(row)">关闭</el-button>
            <el-button size="small" @click="onViewItems(row)">报名详情</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!activities.length" description="暂无活动" />
    </el-card>

    <el-dialog v-model="itemsVisible" title="商家报名商品" width="720px">
      <el-table :data="items" border size="small">
        <el-table-column prop="id" label="ID" width="90" />
        <el-table-column prop="shopId" label="商家" width="90" />
        <el-table-column prop="itemName" label="商品/套餐" min-width="160" />
        <el-table-column prop="originPrice" label="优惠前" width="100" />
        <el-table-column prop="flashPrice" label="优惠后" width="100" />
        <el-table-column label="状态" width="90">
          <template #default="{ row }">
            <el-tag :type="row.status === 1 ? 'success' : 'info'">{{ row.status === 1 ? '已生效' : '已下架' }}</el-tag>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>
  </div>
</template>

<script setup>
// 管理端神抢手活动管理：创建 / 开启（可见性硬门槛）/ 关闭 / 报名统计
import { ref, reactive, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import api from '../../api'

const activities = ref([])
const items = ref([])
const itemsVisible = ref(false)
const form = reactive({ title: '', startAt: '', endAt: '', limitPerUser: '1' })

const statusText = (s) => (s === 1 ? '已开启' : s === 2 ? '已结束' : '未开启')

const load = async () => {
  try {
    activities.value = (await api.adminFlashActivities()) || []
  } catch (e) {
    ElMessage.error('活动列表加载失败')
  }
}

const onCreate = async () => {
  const d = { title: form.title || '神抢手', limitPerUser: Number(form.limitPerUser) || 1 }
  if (form.startAt) d.startAt = form.startAt
  if (form.endAt) d.endAt = form.endAt
  try {
    await api.adminFlashCreate(d)
    ElMessage.success('已创建，请点击「开启」')
    await load()
  } catch (e) {
    ElMessage.error(e?.message || '创建失败')
  }
}

const onOpen = async (row) => {
  await api.adminFlashOpen(row.id)
  ElMessage.success('活动已开启，两端可见')
  await load()
}

const onClose = async (row) => {
  await api.adminFlashClose(row.id)
  ElMessage.success('活动已关闭')
  await load()
}

const onViewItems = async (row) => {
  try {
    items.value = (await api.adminFlashItems(row.id)) || []
    itemsVisible.value = true
  } catch (e) {
    ElMessage.error('报名详情加载失败')
  }
}

onMounted(load)
</script>

<style scoped>
.flash-manage { padding: 4px; }
.box-card { margin-bottom: 16px; }
.tip { font-size: 12px; color: #999; margin-top: 4px; }
</style>
