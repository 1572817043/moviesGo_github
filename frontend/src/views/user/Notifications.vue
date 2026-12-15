<template>
  <div class="notify-page">
    <div class="page-header">
      <div>
        <h2 class="page-title">🔔 消息通知</h2>
        <p class="page-sub">出票、退款、发票与开场提醒都在这里</p>
      </div>
      <n-button v-if="unread > 0" size="small" :loading="readingAll" @click="readAll">
        全部已读
      </n-button>
    </div>

    <div v-if="loading" class="loading-container">
      <n-spin size="large" />
    </div>

    <div v-else-if="!items.length" class="empty-state">
      <div class="empty-icon">🔕</div>
      <h3 class="empty-title">还没有消息</h3>
      <p class="empty-desc">购票、退票、开票后会有通知</p>
    </div>

    <template v-else>
      <div class="notify-list">
        <article
          v-for="item in items"
          :key="item.id"
          class="notify-item"
          :class="{ unread: !item.readFlag, clickable: !!item.link }"
          @click="openItem(item)"
        >
          <div class="notify-icon">{{ iconOf(item.type) }}</div>
          <div class="notify-main">
            <div class="notify-title">
              {{ item.title }}
              <span v-if="!item.readFlag" class="dot"></span>
            </div>
            <div class="notify-content">{{ item.content }}</div>
            <div class="notify-time">{{ item.createTime?.slice(0, 16) }}</div>
          </div>
          <span v-if="item.link" class="notify-arrow">›</span>
        </article>
      </div>

      <div class="pagination-wrap">
        <n-pagination
          v-model:page="page"
          :item-count="total"
          :page-size="size"
          @update:page="load"
        />
      </div>
    </template>
  </div>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useMessage } from 'naive-ui'
import api from '@/utils/api'

const router = useRouter()
const message = useMessage()

const items = ref([])
const unread = ref(0)
const total = ref(0)
const page = ref(1)
const size = 20
const loading = ref(true)
const readingAll = ref(false)

const icons = {
  order: '📦',
  refund: '💸',
  invoice: '🧾',
  coupon: '🎟️',
  forum: '💬',
  system: '🔔',
}

function iconOf(type) {
  return icons[type] || '🔔'
}

async function load() {
  loading.value = true
  try {
    const res = await api.get('/notifications/page', { params: { page: page.value, size } })
    const data = res.data || {}
    items.value = data.records || []
    total.value = data.total || 0
    unread.value = data.unread || 0
  } catch {
    items.value = []
  } finally {
    loading.value = false
  }
}

async function openItem(item) {
  if (!item.readFlag) {
    try {
      await api.put(`/notifications/${item.id}/read`)
      item.readFlag = 1
      unread.value = Math.max(0, unread.value - 1)
      window.dispatchEvent(new Event('notifications:refresh'))
      window.dispatchEvent(new Event('account:refresh'))
    } catch { /* silent */ }
  }
  if (item.link) {
    router.push(item.link)
  }
}

async function readAll() {
  readingAll.value = true
  try {
    await api.put('/notifications/read-all')
    items.value = items.value.map((item) => ({ ...item, readFlag: 1 }))
    unread.value = 0
    window.dispatchEvent(new Event('notifications:refresh'))
    window.dispatchEvent(new Event('account:refresh'))
    message.success('已全部标为已读')
  } finally {
    readingAll.value = false
  }
}

onMounted(load)
</script>

<style scoped>
.notify-page {
  max-width: 900px;
}

.page-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 24px;
}

.page-title {
  margin: 0 0 4px;
  font-size: 26px;
  font-weight: 800;
  color: var(--color-text);
}

.page-sub {
  margin: 0;
  color: var(--color-text-muted);
  font-size: 0.82rem;
}

.loading-container {
  display: flex;
  justify-content: center;
  padding: 100px 0;
}

.empty-state {
  text-align: center;
  padding: 90px 20px;
}

.empty-icon {
  font-size: 56px;
  margin-bottom: 16px;
  opacity: 0.7;
}

.empty-title {
  margin: 0 0 8px;
  color: var(--color-text);
}

.empty-desc {
  margin: 0;
  color: var(--color-text-muted);
  font-size: 0.86rem;
}

.notify-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.notify-item {
  display: flex;
  align-items: flex-start;
  gap: 14px;
  padding: 16px 18px;
  border: 1px solid var(--color-border);
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.02);
  transition: border-color 0.2s, background 0.2s;
}

.notify-item.clickable {
  cursor: pointer;
}

.notify-item.clickable:hover {
  border-color: rgba(229, 9, 20, 0.45);
  background: rgba(229, 9, 20, 0.05);
}

.notify-item.unread {
  border-color: rgba(229, 9, 20, 0.35);
  background: rgba(229, 9, 20, 0.05);
}

.notify-icon {
  width: 36px;
  height: 36px;
  flex: none;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.05);
  font-size: 1.05rem;
}

.notify-main {
  flex: 1;
  min-width: 0;
}

.notify-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-weight: 600;
  color: var(--color-text);
  margin-bottom: 4px;
}

.dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #e50914;
}

.notify-content {
  color: var(--color-text-muted);
  font-size: 0.85rem;
  line-height: 1.55;
}

.notify-time {
  margin-top: 6px;
  color: var(--color-text-muted);
  font-size: 0.72rem;
  opacity: 0.8;
}

.notify-arrow {
  color: var(--color-text-muted);
  font-size: 1.2rem;
  line-height: 1;
}

.pagination-wrap {
  display: flex;
  justify-content: center;
  margin-top: 22px;
}
</style>
