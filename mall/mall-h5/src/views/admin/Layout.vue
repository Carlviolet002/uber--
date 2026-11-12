<template>
  <!-- 管理端布局：桌面左侧菜单 + 顶部用户信息；窄屏侧栏收进抽屉 -->
  <el-container class="layout">
    <el-aside v-if="!isMobile" width="200px" class="aside">
      <div class="logo">校园即时配送平台</div>
      <el-menu router :default-active="route.path" class="menu">
        <el-menu-item v-for="m in menuItems" :key="m.index" :index="m.index">{{ m.title }}</el-menu-item>
      </el-menu>
    </el-aside>
    <el-container>
      <el-header class="header">
        <el-button v-if="isMobile" link class="menu-toggle" @click="drawerOpen = true">☰ 菜单</el-button>
        <span v-if="!isMobile" class="user-info">
          当前用户：{{ userStore.userInfo.nickname || userStore.userInfo.username || '管理员' }}
        </span>
        <el-button type="danger" link @click="onLogout">退出登录</el-button>
      </el-header>
      <el-main class="main">
        <router-view />
      </el-main>
    </el-container>
  </el-container>

  <!-- 窄屏：复用同一份菜单，避免两处维护 -->
  <el-drawer v-model="drawerOpen" direction="ltr" size="200px" :with-header="false" class="admin-drawer">
    <div class="logo">校园即时配送平台</div>
    <el-menu router :default-active="route.path" class="menu" @select="drawerOpen = false">
      <el-menu-item v-for="m in menuItems" :key="m.index" :index="m.index">{{ m.title }}</el-menu-item>
    </el-menu>
  </el-drawer>
</template>

<script setup>
// 管理端布局：el-menu router 模式联动子路由；窄屏用抽屉承载同一份菜单
import { ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessageBox } from 'element-plus'
import { useUserStore } from '../../stores/user'
import { useBreakpoint } from '../../composables/useBreakpoint'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const { isMobile } = useBreakpoint()
const drawerOpen = ref(false)

// 菜单单一数据源：桌面侧栏与窄屏抽屉共用
const menuItems = [
  { index: '/admin/dashboard', title: '运营数据看板' },
  { index: '/admin/users', title: '用户管理' },
  { index: '/admin/shops', title: '商家管理' },
  { index: '/admin/riders', title: '骑手管理' },
  { index: '/admin/orders', title: '订单监控' },
  { index: '/admin/reviews', title: '评价管理' },
  { index: '/admin/dispatch', title: '派单管理' },
  { index: '/admin/simulation', title: '策略仿真对比' },
  { index: '/admin/flash', title: '神抢手活动' }
]

// 退出登录
const onLogout = async () => {
  try {
    await ElMessageBox.confirm('确认退出登录吗？', '提示', { type: 'warning' })
  } catch (e) {
    return // 用户取消
  }
  userStore.logout()
  router.push('/portal')
}
</script>

<style scoped>
.layout {
  height: 100vh;
}
.aside {
  background: #001529;
  overflow-x: hidden;
}
.logo {
  height: 60px;
  line-height: 60px;
  text-align: center;
  color: #ffc300;
  font-size: 15px;
  font-weight: 600;
}
.menu {
  border-right: none;
  /* el-menu 自带白色底，会盖住 .aside 的深蓝；必须把菜单自身背景改成同色 */
  --el-menu-bg-color: #001529;
  background-color: #001529;
  /* 全局主色是黄，默认的 hover 背景会泛浅黄；改成深蓝浅一档 */
  --el-menu-hover-bg-color: #00213d;
}
.menu :deep(.el-menu-item) {
  color: rgba(255, 255, 255, 0.75);
}
.menu :deep(.el-menu-item.is-active) {
  color: #333;
  background: #ffc300;
}
.menu :deep(.el-menu-item:hover) {
  color: #fff;
  background: #00213d;
}
.header {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 16px;
  background: #fff;
  border-bottom: 1px solid #e4e7ed;
}
/* 窄屏汉堡：把后续内容推到右侧；宽屏无此按钮时仍保持 flex-end */
.menu-toggle {
  margin-right: auto;
  font-size: 16px;
}
.user-info {
  color: #606266;
  font-size: 14px;
}
.main {
  background: #f0f2f5;
}
/* 抽屉沿用侧栏的深蓝原版配色 */
.admin-drawer :deep(.el-drawer__body) {
  padding: 0;
  background: #001529;
}
</style>
