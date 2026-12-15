<template>
  <div class="history-page">
    <div class="page-head">
      <div>
        <h1 class="page-title">🎞️ 我的观影记录</h1>
      </div>
      <n-button type="error" @click="$router.push('/movies')">去发现好片</n-button>
    </div>

    <!-- 统计卡 -->
    <div class="stat-grid">
      <div class="stat-card">
        <div class="stat-value">{{ stats.total }}</div>
        <div class="stat-label">累计观影</div>
      </div>
      <div class="stat-card">
        <div class="stat-value">{{ stats.avgRating || '—' }}</div>
        <div class="stat-label">平均评分</div>
      </div>
      <div class="stat-card">
        <div class="stat-value">{{ stats.favoriteCount }}</div>
        <div class="stat-label">收藏影片</div>
      </div>
      <div class="stat-card">
        <div class="stat-value">{{ stats.thisMonth }}</div>
        <div class="stat-label">近 30 天</div>
      </div>
    </div>

    <!-- 口味画像 -->
    <div v-if="stats.topGenres?.length" class="taste-card">
      <div class="taste-title">口味画像</div>
      <div class="taste-list">
        <div v-for="g in stats.topGenres" :key="g.name" class="taste-item">
          <span class="taste-name">{{ g.name }}</span>
          <div class="taste-bar"><i :style="{ width: Math.min(100, g.pct * 2) + '%' }" /></div>
          <span class="taste-pct">{{ g.pct }}%</span>
        </div>
      </div>
    </div>

    <!-- 筛选 -->
    <div class="filter-bar">
      <n-input v-model:value="keyword" placeholder="搜索片名" clearable style="max-width: 220px" @update:value="onFilter" />
      <n-select v-model:value="genre" :options="genreOptions" placeholder="全部类型" clearable style="width: 150px" @update:value="onFilter" />
      <n-select v-model:value="sort" :options="sortOptions" style="width: 140px" @update:value="onFilter" />
      <span class="result-hint">共 {{ total }} 条记录</span>
    </div>

    <!-- 列表 -->
    <n-spin :show="loading">
      <div v-if="records.length" class="record-list">
        <div v-for="r in records" :key="r.id" class="record-card">
          <img class="record-poster" :src="getMoviePoster(r.title, r.posterPath)" :alt="r.title" @click="$router.push(`/detail/${r.movieId}`)" />
          <div class="record-main">
            <div class="record-top">
              <h3 class="record-title" @click="$router.push(`/detail/${r.movieId}`)">{{ r.title }}</h3>
              <n-tag size="small" :bordered="false">{{ r.genre }}</n-tag>
            </div>
            <div class="record-meta">
              <span>{{ formatDate(r.watchedAt) }}</span>
              <span class="dot">·</span>
              <span>{{ r.source === 'offline' ? '线下观影' : '线上购票' }}</span>
            </div>
            <div class="record-rate">
              <n-rate :value="r.rating || 0" :size="18" @update:value="(v) => updateRating(r, v)" />
              <span class="rate-text">{{ r.rating ? r.rating + ' 星' : '未评分' }}</span>
            </div>
          </div>
          <div class="record-actions">
            <n-tooltip trigger="hover">
              <template #trigger>
                <button class="icon-btn" :class="{ on: r.favorite === 1 }" @click="toggleFav(r)">
                  {{ r.favorite === 1 ? '❤️' : '🤍' }}
                </button>
              </template>
              {{ r.favorite === 1 ? '取消收藏' : '加入收藏' }}
            </n-tooltip>
            <n-popconfirm @positive-click="remove(r)">
              <template #trigger>
                <button class="icon-btn" title="删除记录">🗑️</button>
              </template>
              删除这条观影记录？推荐结果会随之更新。
            </n-popconfirm>
          </div>
        </div>
      </div>
      <n-empty v-else description="还没有观影记录" class="empty">
        <template #extra>
          <n-button size="small" type="error" @click="$router.push('/movies')">去看电影</n-button>
        </template>
      </n-empty>
    </n-spin>

    <div v-if="total > pageSize" class="pager">
      <n-pagination v-model:page="page" :page-size="pageSize" :item-count="total" @update:page="load" />
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { createDiscreteApi } from 'naive-ui'
import api from '@/utils/api'
import { getMoviePoster } from '@/utils/poster'

const { message } = createDiscreteApi(['message'])

const records = ref([])
const stats = ref({ total: 0, avgRating: 0, favoriteCount: 0, thisMonth: 0, topGenres: [] })
const loading = ref(false)
const page = ref(1)
const pageSize = 12
const total = ref(0)
const keyword = ref('')
const genre = ref(null)
const sort = ref('time')

const genreOptions = [
  '动作', '喜剧', '剧情', '科幻', '爱情', '悬疑', '恐怖', '动画', '奇幻', '犯罪', '战争', '历史', '武侠', '纪录片', '音乐'
].map((g) => ({ label: g, value: g }))

const sortOptions = [
  { label: '按观看时间', value: 'time' },
  { label: '按我的评分', value: 'rating' },
]

function formatDate(v) {
  if (!v) return '—'
  return String(v).slice(0, 10)
}

async function load() {
  loading.value = true
  try {
    const res = await api.get('/watch-history/my', {
      params: { page: page.value, size: pageSize, keyword: keyword.value || undefined, genre: genre.value || undefined, sort: sort.value },
    })
    records.value = res.data?.records || []
    total.value = res.data?.total || 0
  } catch (e) {
    console.error(e)
  } finally {
    loading.value = false
  }
}

async function loadStats() {
  try {
    const res = await api.get('/watch-history/stats')
    stats.value = res.data || stats.value
  } catch (e) {
    console.error(e)
  }
}

function onFilter() {
  page.value = 1
  load()
}

async function updateRating(r, v) {
  try {
    await api.put(`/watch-history/${r.id}`, { rating: v })
    r.rating = v
    message.success('评分已更新')
    loadStats()
  } catch (e) {
    console.error(e)
  }
}

async function toggleFav(r) {
  const next = r.favorite === 1 ? 0 : 1
  try {
    await api.put(`/watch-history/${r.id}`, { favorite: next })
    r.favorite = next
    loadStats()
  } catch (e) {
    console.error(e)
  }
}

async function remove(r) {
  try {
    await api.delete(`/watch-history/${r.id}`)
    message.success('已删除')
    load()
    loadStats()
  } catch (e) {
    console.error(e)
  }
}

onMounted(() => {
  load()
  loadStats()
})
</script>

<style scoped>
.history-page {
  max-width: 1100px;
  margin: 0 auto;
  padding: 88px 24px 64px;
  color: #e8e8e8;
}

.page-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 24px;
}

.page-title {
  margin: 0 0 6px;
  font-size: 1.7rem;
}

.stat-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 12px;
  margin-bottom: 16px;
}

.stat-card {
  background: #171717;
  border: 1px solid #2a2a2a;
  border-radius: 12px;
  padding: 18px 20px;
}

.stat-value {
  font-size: 1.8rem;
  font-weight: 700;
  color: #fff;
  line-height: 1.1;
}

.stat-label {
  margin-top: 6px;
  color: #8f8f8f;
  font-size: 0.8rem;
}

.taste-card {
  background: #171717;
  border: 1px solid #2a2a2a;
  border-radius: 12px;
  padding: 16px 20px;
  margin-bottom: 20px;
}

.taste-title {
  font-size: 0.85rem;
  color: #9a9a9a;
  margin-bottom: 12px;
}

.taste-list {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px 28px;
}

.taste-item {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 0.85rem;
}

.taste-name {
  width: 52px;
  color: #d8d8d8;
}

.taste-bar {
  flex: 1;
  height: 6px;
  border-radius: 3px;
  background: #262626;
  overflow: hidden;
}

.taste-bar i {
  display: block;
  height: 100%;
  border-radius: 3px;
  background: linear-gradient(90deg, #7a1016, #e50914);
}

.taste-pct {
  width: 38px;
  text-align: right;
  color: #8f8f8f;
}

.filter-bar {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 18px;
  flex-wrap: wrap;
}

.result-hint {
  margin-left: auto;
  color: #7f7f7f;
  font-size: 0.82rem;
}

.record-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.record-card {
  display: flex;
  align-items: center;
  gap: 16px;
  background: #151515;
  border: 1px solid #262626;
  border-radius: 12px;
  padding: 12px 16px 12px 12px;
  transition: border-color 0.2s;
}

.record-card:hover {
  border-color: #3a3a3a;
}

.record-poster {
  width: 62px;
  height: 87px;
  object-fit: cover;
  border-radius: 6px;
  cursor: pointer;
  flex-shrink: 0;
}

.record-main {
  flex: 1;
  min-width: 0;
}

.record-top {
  display: flex;
  align-items: center;
  gap: 10px;
}

.record-title {
  margin: 0;
  font-size: 1rem;
  cursor: pointer;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.record-title:hover {
  color: #e50914;
}

.record-meta {
  margin: 6px 0;
  color: #7f7f7f;
  font-size: 0.78rem;
}

.record-meta .dot {
  margin: 0 6px;
}

.record-rate {
  display: flex;
  align-items: center;
  gap: 8px;
}

.rate-text {
  color: #9a9a9a;
  font-size: 0.78rem;
}

.record-actions {
  display: flex;
  align-items: center;
  gap: 6px;
}

.icon-btn {
  width: 34px;
  height: 34px;
  border-radius: 8px;
  border: 1px solid #2f2f2f;
  background: #1c1c1c;
  cursor: pointer;
  font-size: 0.95rem;
  transition: all 0.2s;
}

.icon-btn:hover {
  border-color: #e50914;
}

.icon-btn.on {
  border-color: #e50914;
  background: #241012;
}

.pager {
  margin-top: 22px;
  display: flex;
  justify-content: center;
}

.empty {
  padding: 60px 0;
}

@media (max-width: 760px) {
  .stat-grid {
    grid-template-columns: repeat(2, 1fr);
  }
  .taste-list {
    grid-template-columns: 1fr;
  }
  .page-head {
    flex-direction: column;
    align-items: flex-start;
  }
}
</style>
