<template>
  <div class="coupons-page">
    <div class="page-header">
      <h2 class="page-title">🎟️ 我的优惠券</h2>
      <div class="head-right">
        <router-link to="/coupons" class="center-link">去领券中心 →</router-link>
        <div class="coupon-tabs">
          <button
            v-for="tab in tabs"
            :key="tab.key"
            type="button"
            :class="{ active: activeTab === tab.key }"
            @click="activeTab = tab.key"
          >
            {{ tab.label }} <span class="tab-count">{{ grouped[tab.key].length }}</span>
          </button>
        </div>
      </div>
    </div>

    <div v-if="loading" class="loading-container">
      <n-spin size="large" />
    </div>

    <div v-else-if="!list.length" class="empty-state">
      <div class="empty-icon">🎟️</div>
      <h3 class="empty-title">还没有优惠券</h3>
      <p class="empty-desc">下单、活动或会员升级时会发放，记得回来看看</p>
      <n-button type="primary" @click="$router.push('/movies')">去选片</n-button>
    </div>

    <div v-else-if="!grouped[activeTab].length" class="empty-state">
      <div class="empty-icon">{{ activeTab === 'unused' ? '🎫' : '🗂️' }}</div>
      <h3 class="empty-title">{{ emptyText }}</h3>
      <p v-if="activeTab === 'unused'" class="empty-desc">当前没有可用的券，去选片时会自动匹配最优券</p>
    </div>

    <div v-else class="coupon-grid">
      <article
        v-for="coupon in grouped[activeTab]"
        :key="coupon.id"
        class="coupon-card"
        :class="{ disabled: activeTab !== 'unused' }"
      >
        <div class="coupon-amount">
          <span class="cny">¥</span>
          <b>{{ Number(coupon.amount || 0).toFixed(0) }}</b>
          <span class="threshold">满 {{ Number(coupon.threshold || 0).toFixed(0) }} 可用</span>
        </div>
        <div class="coupon-body">
          <div class="coupon-name">{{ coupon.name || '优惠券' }}</div>
          <div class="coupon-meta">
            <span v-if="coupon.expireAt">有效期至 {{ coupon.expireAt.slice(0, 10) }}</span>
            <span v-if="coupon.orderId">订单 #{{ coupon.orderId }}</span>
          </div>
          <div class="coupon-foot">
            <span class="coupon-state" :class="statusOf(coupon)">{{ stateText(coupon) }}</span>
            <n-button
              v-if="statusOf(coupon) === 'unused'"
              size="tiny"
              type="error"
              @click="$router.push('/movies')"
            >
              去使用
            </n-button>
          </div>
        </div>
      </article>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import api from '@/utils/api'

const list = ref([])
const loading = ref(true)
const activeTab = ref('unused')

const tabs = [
  { key: 'unused', label: '可用' },
  { key: 'used', label: '已使用' },
  { key: 'expired', label: '已过期' },
]

function statusOf(coupon) {
  if (coupon.status === 'used') return 'used'
  if (coupon.status === 'expired') return 'expired'
  if (coupon.expireAt && new Date(coupon.expireAt.replace(' ', 'T')) < new Date()) return 'expired'
  return 'unused'
}

const grouped = computed(() => {
  const map = { unused: [], used: [], expired: [] }
  for (const coupon of list.value) {
    map[statusOf(coupon)].push(coupon)
  }
  for (const key of Object.keys(map)) {
    map[key].sort((a, b) => String(a.expireAt || '').localeCompare(String(b.expireAt || '')))
  }
  return map
})

const emptyText = computed(() => {
  if (activeTab.value === 'used') return '还没有使用过优惠券'
  if (activeTab.value === 'expired') return '没有已过期的优惠券'
  return '暂无可用优惠券'
})

function stateText(coupon) {
  const status = statusOf(coupon)
  if (status === 'used') return '已使用'
  if (status === 'expired') return '已过期'
  return '待使用'
}

onMounted(async () => {
  try {
    const res = await api.get('/coupons/my')
    list.value = res.data || []
  } catch {
    list.value = []
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.coupons-page {
  max-width: 1080px;
}

.page-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 28px;
}

.page-title {
  margin: 0;
  font-size: 26px;
  font-weight: 800;
  color: var(--color-text);
}

.head-right {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
}

.center-link {
  color: #ff5a63;
  font-size: 0.84rem;
  text-decoration: none;
  white-space: nowrap;
}

.center-link:hover {
  text-decoration: underline;
}

.coupon-tabs {
  display: flex;
  gap: 6px;
  padding: 4px;
  border: 1px solid var(--color-border);
  border-radius: 999px;
}

.coupon-tabs button {
  border: none;
  background: transparent;
  color: var(--color-text-muted);
  padding: 6px 14px;
  border-radius: 999px;
  font-size: 0.84rem;
  cursor: pointer;
  transition: all 0.2s;
}

.coupon-tabs button.active {
  background: #e50914;
  color: #fff;
}

.tab-count {
  margin-left: 4px;
  font-size: 0.76rem;
  opacity: 0.85;
}

.loading-container {
  display: flex;
  justify-content: center;
  padding: 100px 0;
}

.empty-state {
  text-align: center;
  padding: 80px 20px;
}

.empty-icon {
  font-size: 56px;
  margin-bottom: 16px;
  opacity: 0.75;
}

.empty-title {
  margin: 0 0 8px;
  color: var(--color-text);
}

.empty-desc {
  margin: 0 0 18px;
  color: var(--color-text-muted);
  font-size: 0.86rem;
}

.coupon-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(320px, 1fr));
  gap: 16px;
}

.coupon-card {
  display: flex;
  border: 1px solid rgba(229, 9, 20, 0.35);
  border-radius: 12px;
  overflow: hidden;
  background: linear-gradient(135deg, rgba(229, 9, 20, 0.10), rgba(20, 20, 20, 0.6));
}

.coupon-card.disabled {
  border-color: var(--color-border);
  background: rgba(255, 255, 255, 0.02);
  opacity: 0.7;
}

.coupon-amount {
  width: 128px;
  flex: none;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 2px;
  padding: 18px 10px;
  color: #ff5a63;
  border-right: 1px dashed rgba(229, 9, 20, 0.3);
}

.coupon-card.disabled .coupon-amount {
  color: var(--color-text-muted);
  border-right-color: var(--color-border);
}

.coupon-amount .cny {
  font-size: 0.8rem;
}

.coupon-amount b {
  font-size: 2rem;
  line-height: 1;
}

.coupon-amount .threshold {
  font-size: 0.7rem;
  color: var(--color-text-muted);
}

.coupon-body {
  flex: 1;
  min-width: 0;
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.coupon-name {
  font-weight: 700;
  color: var(--color-text);
}

.coupon-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  font-size: 0.76rem;
  color: var(--color-text-muted);
}

.coupon-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: auto;
}

.coupon-state {
  font-size: 0.76rem;
  padding: 2px 8px;
  border-radius: 999px;
  border: 1px solid currentColor;
}

.coupon-state.unused {
  color: #ff5a63;
}

.coupon-state.used,
.coupon-state.expired {
  color: var(--color-text-muted);
}

@media (max-width: 640px) {
  .coupon-grid {
    grid-template-columns: 1fr;
  }
}
</style>
