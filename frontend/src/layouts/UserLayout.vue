<template>
  <div class="user-shell">
    <header class="navbar" :class="{ scrolled: isScrolled }">
      <div class="navbar-inner">
        <router-link to="/" class="brand">
          <span class="brand-icon">🎬</span>
          <span class="brand-text">Moviego</span>
        </router-link>

        <nav class="nav-links">
          <router-link to="/" class="nav-item" exact-active-class="active">首页</router-link>
          <router-link to="/movies" class="nav-item" active-class="active">电影列表</router-link>
          <router-link to="/forum" class="nav-item" active-class="active">影迷圈</router-link>
          <router-link to="/coupons" class="nav-item" active-class="active">领券中心</router-link>
          <router-link to="/assistant" class="nav-item" active-class="active">购票助手</router-link>
          <template v-if="auth.isLoggedIn">
            <router-link to="/account" class="nav-item" active-class="active">个人中心</router-link>
          </template>
        </nav>

        <div class="user-area">
          <n-popover v-model:show="notifyOpen" v-if="auth.isLoggedIn" trigger="click" placement="bottom-end" :width="330" :show-arrow="false">
            <template #trigger>
              <button class="notify-btn" aria-label="通知">
                🔔
                <span v-if="unread" class="notify-dot">{{ unread > 9 ? '9+' : unread }}</span>
              </button>
            </template>
            <div class="notify-panel">
              <div class="notify-head">
                <b>通知</b>
                <button v-if="unread" class="notify-readall" @click="readAll">全部已读</button>
              </div>
              <div v-if="notifications.length" class="notify-list">
                <div
                  v-for="n in notifications"
                  :key="n.id"
                  class="notify-item"
                  :class="{ unread: !n.readFlag }"
                  @click="openNotify(n)"
                >
                  <div class="n-title">{{ n.title }}</div>
                  <div class="n-content">{{ n.content }}</div>
                  <div class="n-time">{{ n.createTime?.slice(5, 16) }}</div>
                </div>
              </div>
              <div v-else class="notify-empty">暂无通知</div>
              <router-link to="/account/notifications" class="notify-more" @click="notifyOpen = false">查看全部通知 →</router-link>
            </div>
          </n-popover>
          <n-dropdown v-if="auth.isLoggedIn" trigger="hover" :options="userMenuOptions" @select="onUserMenuSelect">
            <n-button text class="user-btn">
              <span class="user-avatar">👤</span>
              <span class="user-name">欢迎，{{ auth.user?.name || '用户' }}</span>
            </n-button>
          </n-dropdown>
          <template v-else>
            <n-button text @click="$router.push('/login')">登录</n-button>
            <n-button type="error" size="small" @click="$router.push('/register')">注册</n-button>
          </template>
        </div>
      </div>
    </header>

    <main class="page-main">
      <router-view />
    </main>

    <footer class="site-footer">
      <div class="footer-inner">
        <div class="footer-brand">
          <span class="brand-icon">🎬</span>
          <span>Moviego - 在线电影票务平台</span>
        </div>
        <p class="footer-copy">&copy; 2026 Moviego. Java web课程设计</p>
      </div>
    </footer>

    <AiAssistant v-if="!hideFloatingAi" />
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/stores/auth'
import api from '@/utils/api'
import { h } from 'vue'
import { PersonCircleOutline, LogOutOutline } from '@vicons/ionicons5'
import AiAssistant from '@/components/ai/AiAssistant.vue'

const auth = useAuthStore()
const router = useRouter()
const route = useRoute()
// 持久对话页本身就有完整聊天区，隐藏右下角悬浮助手，避免两个入口打架
const hideFloatingAi = computed(() => route.path.startsWith('/assistant'))
const isScrolled = ref(false)
const notifications = ref([])
const unread = ref(0)
const notifyOpen = ref(false)
let notifyTimer = null

async function loadNotifications() {
  if (!auth.isLoggedIn) {
    notifications.value = []
    unread.value = 0
    return
  }
  try {
    const res = await api.get('/notifications')
    notifications.value = res.data?.list || []
    unread.value = res.data?.unread || 0
  } catch { /* silent */ }
}

async function readAll() {
  try {
    await api.put('/notifications/read-all')
    loadNotifications()
    window.dispatchEvent(new Event('account:refresh'))
  } catch { /* silent */ }
}

async function openNotify(item) {
  notifyOpen.value = false
  if (!item.readFlag) {
    try {
      await api.put(`/notifications/${item.id}/read`)
    } catch { /* silent */ }
  }
  loadNotifications()
  window.dispatchEvent(new Event('account:refresh'))
  if (item.link) {
    router.push(item.link)
  }
}

const navItems = [
  { label: '首页', path: '/' },
  { label: '电影列表', path: '/movies' },
]

const userMenuOptions = computed(() => {
  const items = []
  items.push({ key: 'profile', label: '👤 个人资料' })
  items.push({ key: 'orders', label: '📦 我的订单' })
  items.push({ key: 'coupons', label: '🎁 领券中心' })
  items.push({ key: 'myCoupons', label: '🎟️ 我的优惠券' })
  items.push({ key: 'favorites', label: '❤️ 我的收藏' })
  items.push({ key: 'history', label: '🎞️ 观影记录' })
  if (auth.isAdmin) {
    items.push({ type: 'divider' })
    items.push({ key: 'admin', label: '后台管理' })
  }
  items.push({ type: 'divider' })
  items.push({ key: 'logout', label: '退出登录' })
  return items
})

function onUserMenuSelect(key) {
  if (key === 'profile') router.push('/account/profile')
  else if (key === 'orders') router.push('/account/orders')
  else if (key === 'coupons') router.push('/coupons')
  else if (key === 'myCoupons') router.push('/account/coupons')
  else if (key === 'favorites') router.push('/account/favorites')
  else if (key === 'history') router.push('/account/history')
  else if (key === 'admin') router.push('/admin')
  else if (key === 'logout') {
    auth.logout()
    router.push('/')
  }
}

function onScroll() {
  isScrolled.value = window.scrollY > 50
}

onMounted(() => {
  window.addEventListener('scroll', onScroll, { passive: true })
  window.addEventListener('notifications:refresh', loadNotifications)
  loadNotifications()
  notifyTimer = setInterval(loadNotifications, 45000)
})
onUnmounted(() => {
  window.removeEventListener('scroll', onScroll)
  window.removeEventListener('notifications:refresh', loadNotifications)
  if (notifyTimer) clearInterval(notifyTimer)
})
</script>

<style scoped>
.notify-btn {
  position: relative;
  border: none;
  background: transparent;
  font-size: 1.05rem;
  cursor: pointer;
  margin-right: 14px;
  line-height: 1;
}

.notify-dot {
  position: absolute;
  top: -5px;
  right: -8px;
  min-width: 16px;
  height: 16px;
  padding: 0 4px;
  border-radius: 8px;
  background: #e50914;
  color: #fff;
  font-size: 0.62rem;
  line-height: 16px;
  text-align: center;
}

.notify-panel {
  padding: 2px;
}

.notify-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 4px 6px 10px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.07);
}

.notify-head b {
  font-size: 0.86rem;
  color: #eee;
}

.notify-readall {
  border: none;
  background: transparent;
  color: #ff8a80;
  font-size: 0.72rem;
  cursor: pointer;
}

.notify-list {
  max-height: 340px;
  overflow-y: auto;
}

.notify-item {
  padding: 9px 8px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.05);
  cursor: pointer;
}

.notify-item:hover {
  background: rgba(255, 255, 255, 0.04);
}

.notify-item.unread .n-title::before {
  content: '';
  display: inline-block;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #e50914;
  margin-right: 6px;
  vertical-align: middle;
}

.n-title {
  font-size: 0.8rem;
  color: #f0f0f0;
  font-weight: 600;
}

.n-content {
  margin-top: 3px;
  font-size: 0.74rem;
  color: #a8a8a8;
  line-height: 1.45;
}

.n-time {
  margin-top: 4px;
  font-size: 0.66rem;
  color: #6f6f6f;
}

.notify-empty {
  padding: 26px;
  text-align: center;
  color: #7a7a7a;
  font-size: 0.78rem;
}

.notify-more {
  display: block;
  padding: 10px 8px 4px;
  text-align: center;
  color: #ff5a63;
  font-size: 0.76rem;
  text-decoration: none;
}

.notify-more:hover {
  text-decoration: underline;
}

.user-shell {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  background: #0f0f0f;
}

.navbar {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  z-index: 100;
  height: 64px;
  transition: background 0.3s, backdrop-filter 0.3s, box-shadow 0.3s;
  background: transparent;
}

.navbar.scrolled {
  background: rgba(15, 15, 15, 0.95);
  backdrop-filter: blur(10px);
  box-shadow: 0 1px 8px rgba(0, 0, 0, 0.3);
}

.navbar-inner {
  max-width: 1280px;
  margin: 0 auto;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 24px;
}

.brand {
  display: flex;
  align-items: center;
  gap: 8px;
  text-decoration: none;
  color: #fff;
}

.brand-icon { font-size: 1.5rem; }

.brand-text {
  font-family: var(--font-heading);
  font-size: 1.3rem;
  font-weight: 700;
  color: var(--color-accent);
}

.nav-links { display: flex; gap: 6px; }

.nav-item {
  color: #e0e0e0;
  padding: 10px 18px;
  border-radius: 24px;
  text-decoration: none;
  font-size: 0.95rem;
  font-weight: 500;
  position: relative;
  transition: all 0.3s cubic-bezier(0.4, 0, 0.2, 1);
  background: transparent;
}

.nav-item:hover {
  color: #fff;
  background: linear-gradient(135deg, rgba(229, 9, 20, 0.15), rgba(255, 159, 28, 0.1));
  transform: translateY(-2px);
}

.nav-item.active {
  color: #fff;
  background: linear-gradient(135deg, #e50914, #c40812);
  box-shadow: 0 4px 15px rgba(229, 9, 20, 0.3);
}

.nav-item.active:hover {
  transform: translateY(-2px);
  box-shadow: 0 6px 20px rgba(229, 9, 20, 0.4);
}

.user-area { display: flex; align-items: center; gap: 8px; }

.user-btn { display: flex; align-items: center; gap: 6px; color: #e0e0e0; }
.user-btn:hover { color: #e50914; }
.user-avatar { font-size: 1.1rem; }
.user-name { font-size: 0.9rem; }

.page-main {
  flex: 1;
  margin-top: 64px;
  background: #0f0f0f;
  position: relative;
  z-index: 2;
}

.site-footer {
  background: #1a1a1a;
  border-top: 1px solid #2d2d2d;
  padding: 32px 24px;
  text-align: center;
  position: relative;
  z-index: 2;
}

.footer-inner {
  max-width: 1280px;
  margin: 0 auto;
}

.footer-brand {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  color: #e0e0e0;
  font-size: 0.9rem;
  font-weight: 500;
  margin-bottom: 8px;
}

.footer-copy { color: #c0c0c0; font-size: 0.8rem; }

@media (max-width: 992px) {
  .nav-links { gap: 4px; }
  .nav-item { padding: 8px 14px; font-size: 0.9rem; }
}

@media (max-width: 768px) {
  .nav-links { gap: 2px; }
  .nav-item { padding: 6px 10px; font-size: 0.8rem; }
  .user-name { display: none; }
}
</style>
