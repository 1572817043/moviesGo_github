<template>
  <div class="center-page">
    <header class="page-head">
      <div>
        <h1>🎁 领券中心</h1>
        <p class="sub">先领券，结算时自动匹配最优一张；每种券每人限领一张</p>
      </div>
      <router-link v-if="auth.isLoggedIn" to="/account/coupons" class="my-link">我的优惠券 →</router-link>
    </header>

    <div v-if="loading" class="loading"><n-spin size="large" /></div>

    <div v-else-if="!coupons.length" class="empty">
      <div class="empty-icon">🎫</div>
      <p>当前没有可领取的优惠券</p>
    </div>

    <div v-else class="coupon-grid">
      <article v-for="c in coupons" :key="c.id" class="coupon-card" :class="{ done: c.claimedByMe || c.remaining === 0 }">
        <div class="amount">
          <span class="cny">¥</span>
          <b>{{ Number(c.amount || 0).toFixed(0) }}</b>
          <span class="threshold">满 {{ Number(c.threshold || 0).toFixed(0) }} 可用</span>
        </div>
        <div class="body">
          <div class="name">{{ c.name }}</div>
          <div class="meta">
            <span>有效期 {{ c.validDays }} 天</span>
            <span>剩余 {{ c.remaining }} 张</span>
          </div>
          <div class="foot">
            <span class="tag" :class="{ gray: c.claimedByMe || c.remaining === 0 }">
              {{ c.claimedByMe ? '已领取' : (c.remaining === 0 ? '已抢完' : '可领取') }}
            </span>
            <n-button
              v-if="c.claimedByMe"
              size="small"
              secondary
              @click="$router.push('/account/coupons')"
            >查看我的券</n-button>
            <n-button
              v-else-if="c.remaining === 0"
              size="small"
              disabled
            >已抢完</n-button>
            <n-button
              v-else
              size="small"
              type="error"
              :loading="claimingId === c.id"
              @click="claim(c)"
            >{{ auth.isLoggedIn ? '立即领取' : '登录领取' }}</n-button>
          </div>
        </div>
      </article>
    </div>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useMessage } from 'naive-ui'
import api from '@/utils/api'
import { useAuthStore } from '@/stores/auth'

const router = useRouter()
const message = useMessage()
const auth = useAuthStore()

const coupons = ref([])
const loading = ref(true)
const claimingId = ref(null)

async function load() {
  loading.value = true
  try {
    const res = await api.get('/coupons/available')
    coupons.value = res.data || []
  } catch {
    coupons.value = []
  } finally {
    loading.value = false
  }
}

async function claim(coupon) {
  if (!auth.isLoggedIn) {
    router.push({ path: '/login', query: { redirect: '/coupons' } })
    return
  }
  claimingId.value = coupon.id
  try {
    await api.post(`/coupons/${coupon.id}/claim`)
    coupon.claimedByMe = true
    coupon.remaining = Math.max(0, coupon.remaining - 1)
    window.dispatchEvent(new Event('account:refresh'))
    message.success('领取成功，可在「我的优惠券」查看')
  } catch (e) {
    message.error(e?.message || '领取失败')
    load()
  } finally {
    claimingId.value = null
  }
}

onMounted(load)
</script>

<style scoped>
.center-page {
  max-width: 1080px;
  margin: 0 auto;
  padding: 32px 24px 60px;
  color: var(--color-text);
}

.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 28px;
}

.page-head h1 {
  margin: 0 0 6px;
  font-size: 1.6rem;
}

.sub {
  margin: 0;
  color: var(--color-text-muted);
  font-size: 0.84rem;
}

.my-link {
  color: #ff5a63;
  font-size: 0.84rem;
  text-decoration: none;
  white-space: nowrap;
}

.my-link:hover {
  text-decoration: underline;
}

.loading {
  display: flex;
  justify-content: center;
  padding: 100px 0;
}

.empty {
  text-align: center;
  padding: 90px 20px;
  color: var(--color-text-muted);
}

.empty-icon {
  font-size: 54px;
  margin-bottom: 12px;
  opacity: 0.7;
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

.coupon-card.done {
  border-color: var(--color-border);
  background: rgba(255, 255, 255, 0.02);
}

.amount {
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

.coupon-card.done .amount {
  color: var(--color-text-muted);
  border-right-color: var(--color-border);
}

.cny {
  font-size: 0.8rem;
}

.amount b {
  font-size: 2rem;
  line-height: 1;
}

.threshold {
  font-size: 0.7rem;
  color: var(--color-text-muted);
}

.body {
  flex: 1;
  min-width: 0;
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.name {
  font-weight: 700;
}

.meta {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  font-size: 0.75rem;
  color: var(--color-text-muted);
}

.foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: auto;
}

.tag {
  font-size: 0.74rem;
  padding: 2px 8px;
  border-radius: 999px;
  color: #ff5a63;
  border: 1px solid currentColor;
}

.tag.gray {
  color: var(--color-text-muted);
}

@media (max-width: 640px) {
  .coupon-grid {
    grid-template-columns: 1fr;
  }
}
</style>
