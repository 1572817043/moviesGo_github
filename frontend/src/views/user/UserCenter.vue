<template>
  <div class="uc-page">
    <div class="uc-shell">
      <!-- 侧边栏 -->
      <aside class="uc-side">
        <div class="uc-user">
          <div class="uc-avatar">{{ (auth.user?.name || 'U').slice(0, 1) }}</div>
          <div class="uc-user-info">
            <div class="uc-name">{{ auth.user?.name || '未登录' }}</div>
            <div class="uc-role">{{ auth.isAdmin ? '管理员' : memberText }}</div>
            <div v-if="!auth.isAdmin" class="uc-member">
              <span>累计消费 ¥{{ Number(auth.user?.totalSpent || 0).toFixed(2) }}</span>
              <router-link v-if="couponCount" to="/account/coupons" class="uc-coupon">{{ couponCount }} 张券可用</router-link>
            </div>
          </div>
        </div>

        <div class="uc-stats">
          <div class="uc-stat">
            <b>{{ summary.watched }}</b>
            <span>观影</span>
          </div>
          <div class="uc-stat">
            <b>{{ summary.favorites }}</b>
            <span>收藏</span>
          </div>
          <div class="uc-stat">
            <b>{{ summary.orders }}</b>
            <span>订单</span>
          </div>
        </div>

        <div v-if="summary.topGenre" class="uc-taste">
          口味偏好：<b>{{ summary.topGenre }}</b>
        </div>

        <nav class="uc-nav">
          <router-link
            v-for="item in navItems"
            :key="item.to"
            :to="item.to"
            class="uc-nav-item"
            active-class="active"
          >
            <span class="uc-nav-icon">{{ item.icon }}</span>
            <span>{{ item.label }}</span>
            <span class="uc-nav-count" v-if="item.count !== undefined">{{ item.count }}</span>
          </router-link>
        </nav>
      </aside>

      <!-- 内容区：嵌套路由 -->
      <main class="uc-content">
        <router-view />
      </main>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, watch } from 'vue'
import { useRoute } from 'vue-router'
import api from '@/utils/api'
import { useAuthStore } from '@/stores/auth'

const auth = useAuthStore()
const route = useRoute()

const summary = ref({ watched: 0, favorites: 0, orders: 0, topGenre: '' })
const couponCount = ref(0)
const unread = ref(0)

const memberText = computed(() => {
  const level = auth.user?.memberLevel
  if (level === 'gold') return '金卡会员 · 9 折'
  if (level === 'silver') return '银卡会员 · 95 折'
  return '普通会员'
})

async function loadCoupons() {
  if (!auth.isLoggedIn) return
  try {
    const res = await api.get('/coupons/my')
    const now = Date.now()
    couponCount.value = (res.data || []).filter((c) => {
      if (c.status !== 'unused') return false
      // 过期时间已过但状态还没被定时任务刷新时，不应算作可用
      return !c.expireAt || new Date(c.expireAt.replace(' ', 'T')).getTime() > now
    }).length
  } catch { /* silent */ }
}

const navItems = computed(() => [
  { to: '/account/profile', icon: '👤', label: '个人资料' },
  { to: '/account/orders', icon: '📦', label: '我的订单', count: summary.value.orders },
  { to: '/account/coupons', icon: '🎟️', label: '我的优惠券', count: couponCount.value },
  { to: '/account/favorites', icon: '❤️', label: '我的收藏', count: summary.value.favorites },
  { to: '/account/history', icon: '🎞️', label: '观影记录', count: summary.value.watched },
  { to: '/account/notifications', icon: '🔔', label: '消息通知', count: unread.value },
  { to: auth.user?.id ? `/u/${auth.user.id}` : '/forum', icon: '🌐', label: '影迷圈主页' },
])

async function loadSummary() {
  if (!auth.isLoggedIn) return
  try {
    // 支付/退票会改变累计消费和会员等级，每次进个人中心都重新拉一次
    await auth.fetchMe()
    const [watch, fav, orders, postFav, notify] = await Promise.all([
      api.get('/watch-history/stats'),
      api.get('/favorites', { params: { page: 1, size: 1 } }),
      api.get('/orders/my', { params: { page: 1, size: 1 } }),
      api.get('/forum/favorites', { params: { page: 1, size: 1 } }),
      api.get('/notifications'),
    ])
    loadCoupons()
    unread.value = notify.data?.unread || 0
    summary.value = {
      watched: watch.data?.total || 0,
      // 收藏合并电影与影迷圈帖子，个人中心「我的收藏」里分两个 tab 展示
      favorites: (fav.data?.total || 0) + (postFav.data?.total || 0),
      orders: orders.data?.total || 0,
      topGenre: watch.data?.topGenres?.[0]?.name || '',
    }
  } catch (e) {
    console.error('加载个人中心统计失败', e)
  }
}

onMounted(async () => {
  if (!auth.fetched) await auth.fetchMe()
  loadSummary()
  window.addEventListener('account:refresh', loadSummary)
})

onUnmounted(() => {
  window.removeEventListener('account:refresh', loadSummary)
})

// 切换板块时刷新统计（评分/收藏/删除会改变数量）
watch(() => route.path, loadSummary)
</script>

<style scoped>
.uc-page {
  max-width: 1240px;
  margin: 0 auto;
  padding: 28px 24px 64px;
}

.uc-shell {
  display: grid;
  grid-template-columns: 252px minmax(0, 1fr);
  gap: 22px;
  align-items: start;
}

/* ---------- 侧边栏 ---------- */
.uc-side {
  position: sticky;
  top: 88px;
  background: #151515;
  border: 1px solid #262626;
  border-radius: 14px;
  padding: 20px 16px;
}

.uc-user {
  display: flex;
  align-items: center;
  gap: 12px;
  padding-bottom: 16px;
  border-bottom: 1px solid #242424;
}

.uc-avatar {
  width: 46px;
  height: 46px;
  border-radius: 50%;
  background: linear-gradient(135deg, #7a1016, #e50914);
  color: #fff;
  font-size: 1.2rem;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.uc-name {
  font-size: 0.98rem;
  font-weight: 600;
  color: #fff;
}

.uc-role {
  margin-top: 3px;
  font-size: 0.72rem;
  color: #8a8a8a;
}

.uc-member {
  margin-top: 5px;
  display: flex;
  flex-direction: column;
  gap: 3px;
  font-size: 0.7rem;
  color: #6f6f6f;
}

.uc-coupon {
  display: inline-block;
  width: fit-content;
  padding: 1px 7px;
  border-radius: 10px;
  border: 1px solid rgba(229, 9, 20, 0.35);
  color: #ff8a80;
  background: rgba(229, 9, 20, 0.08);
}

.uc-stats {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 6px;
  padding: 14px 0;
  border-bottom: 1px solid #242424;
}

.uc-stat {
  text-align: center;
}

.uc-stat b {
  display: block;
  font-size: 1.05rem;
  color: #fff;
}

.uc-stat span {
  font-size: 0.7rem;
  color: #7f7f7f;
}

.uc-taste {
  margin-top: 12px;
  padding: 8px 10px;
  border-radius: 8px;
  background: #1c1416;
  border: 1px solid #2c2022;
  font-size: 0.75rem;
  color: #a9a9a9;
}

.uc-taste b {
  color: #e0666c;
  font-weight: 600;
}

.uc-nav {
  margin-top: 14px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.uc-nav-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border-radius: 9px;
  color: #cfcfcf;
  font-size: 0.88rem;
  text-decoration: none;
  transition: background 0.18s, color 0.18s;
}

.uc-nav-item:hover {
  background: #1e1e1e;
  color: #fff;
}

.uc-nav-item.active {
  background: #241012;
  color: #ff5a63;
  font-weight: 600;
}

.uc-nav-icon {
  width: 18px;
  text-align: center;
}

.uc-nav-count {
  margin-left: auto;
  font-size: 0.72rem;
  color: #7f7f7f;
  background: #1f1f1f;
  border-radius: 9px;
  padding: 1px 8px;
}

.uc-nav-item.active .uc-nav-count {
  background: #3a1417;
  color: #ff8a90;
}

/* ---------- 内容区 ---------- */
.uc-content {
  min-width: 0;
}

/* 内嵌页面去掉重复的大上边距 */
.uc-content :deep(.history-page) {
  padding-top: 8px;
}

.uc-content :deep(.orders-page),
.uc-content :deep(.favorites-page),
.uc-content :deep(.profile-page) {
  padding-top: 8px;
}

.uc-content :deep(.profile-page) {
  max-width: 820px;
}

/* 内容区里的板块标题降一级，避免和侧边栏重复强调 */
.uc-content :deep(.page-title) {
  font-size: 1.35rem !important;
  margin-top: 0;
}

@media (max-width: 900px) {
  .uc-shell {
    grid-template-columns: 1fr;
  }
  .uc-side {
    position: static;
  }
  .uc-nav {
    flex-direction: row;
    flex-wrap: wrap;
  }
  .uc-nav-item {
    flex: 1 1 44%;
  }
  .uc-stats {
    max-width: 320px;
  }
}
</style>
