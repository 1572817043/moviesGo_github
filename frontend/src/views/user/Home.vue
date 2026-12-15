<template>
  <div class="home">
    <!-- Hero 轮播区域 -->
    <div class="hero-banner" v-if="featuredMovies.length">
      <n-carousel
        v-model:current-index="currentSlide"
        :interval="5000"
        :autoplay="true"
        dot-type="line"
        :loop="true"
        :show-dot="true"
        :show-arrow="true"
        draggable
        class="hero-carousel"
      >
        <div
          v-for="(movie, idx) in featuredMovies"
          :key="movie.id"
          class="hero-slide"
        >
          <div class="hero-bg">
            <img
              :src="getHeroPoster(movie.title, movie.posterPath)"
              :alt="movie.title"
            />
            <div class="hero-overlay"></div>
          </div>

          <div class="hero-content-wrapper">
            <div class="hero-left">
              <div class="hero-poster-wrap">
                <img
                  :src="getMoviePoster(movie.title, movie.posterPath)"
                  :alt="movie.title"
                  class="hero-poster"
                />
                <div class="hot-badge" :class="runBadge(movie).cls">{{ runBadge(movie).text }}</div>
              </div>
            </div>

            <div class="hero-right">
              <h1 class="hero-title">{{ movie.title }}</h1>
              <div class="hero-meta-tags">
                <span class="meta-tag">{{ movie.genre || '暂无分类' }}</span>
                <span class="meta-tag">{{ movie.director || '知名导演' }}</span>
                <span class="meta-tag">{{ movie.duration || 120 }}分钟</span>
              </div>
              <p class="hero-desc" v-if="movie.description">
                {{ movie.description.length > 80 ? movie.description.slice(0, 80) + '...' : movie.description }}
              </p>
              <div class="hero-bottom">
                <div class="hero-price-wrap">
                  <span class="price-label">票价</span>
                  <span class="price-value">¥{{ Number(movie.price || 0).toFixed(0) }}</span>
                  <span class="price-suffix">起</span>
                </div>
                <n-button type="error" size="large" class="hero-cta" @click="$router.push(`/detail/${movie.id}`)">
                  <template #icon>
                    <n-icon><TicketOutline /></n-icon>
                  </template>
                  查看详细
                </n-button>
              </div>
            </div>
          </div>
        </div>
      </n-carousel>
    </div>

    <!-- 个性化推荐 -->
    <section v-if="recommendations.length" class="rec-section">
      <div class="rec-head">
        <div>
          <h2 class="rec-title">{{ recTitle }}</h2>
          <p v-if="recSubtitle" class="rec-sub">{{ recSubtitle }}</p>
        </div>
        <div class="rec-actions">
          <label v-if="auth.isLoggedIn" class="rec-switch" title="关闭后不再使用你的观影记录">
            <input type="checkbox" v-model="personalized" @change="onPersonalizedChange" />
            <span>个性化推荐</span>
          </label>
          <router-link v-if="auth.isLoggedIn" to="/account/history" class="rec-more">完善观影记录 →</router-link>
        </div>
      </div>
      <div class="rec-row">
        <div
          v-for="m in recommendations"
          :key="m.movieId"
          class="rec-card"
          @click="$router.push(`/detail/${m.movieId}`)"
        >
          <div class="rec-poster">
            <img :src="getMoviePoster(m.title, m.posterPath)" :alt="m.title" loading="lazy" />
            <span class="rec-score">{{ Math.round(m.score) }}<i>%</i></span>
          </div>
          <div class="rec-name">{{ m.title }}</div>
          <div class="rec-genre">{{ m.genre }}</div>
          <div class="rec-reason">{{ m.reason }}</div>
        </div>
      </div>

    </section>

    <!-- 主内容区域 -->
    <div class="main-content">
      <!-- 搜索和分类区域 -->
      <div class="section-header">
        <div class="header-left">
          <h2 class="section-title">🎬 发现好片</h2>
        </div>

        <div class="search-filter-wrap">
          <div class="search-bar">
            <n-input
              v-model:value="searchInput"
              type="text"
              placeholder="搜索电影名称..."
              clearable
              size="large"
              aria-label="搜索电影"
            >
              <template #prefix>
                <n-icon><SearchOutline /></n-icon>
              </template>
            </n-input>
          </div>

          <n-select
            v-model:value="activeGenre"
            :options="genreSelectOptions"
            placeholder="全部类型"
            clearable
            size="large"
            style="width: 150px;"
            aria-label="选择电影类型"
            @update:value="onGenreChange"
          />

          <n-select
            v-model:value="sortBy"
            :options="sortOptions"
            size="large"
            style="width: 140px;"
            @update:value="onSortChange"
          />
        </div>
      </div>

      <!-- 档期筛选 -->
      <div class="run-tabs">
        <button
          v-for="t in runTabs"
          :key="t.value"
          class="run-btn"
          :class="{ active: activeRun === t.value }"
          @click="setRun(t.value)"
        >
          {{ t.label }}
        </button>
        <span class="run-tip">已下映影片保留资料与影评，不再提供购票</span>
      </div>

      <!-- 分类标签 -->
      <div class="genre-tabs">
        <button
          v-for="g in genres"
          :key="g.value"
          :class="{ active: activeGenre === g.value }"
          class="genre-btn"
          @click="setGenre(g.value)"
        >
          <span class="genre-icon">{{ g.icon }}</span>
          <span class="genre-text">{{ g.label }}</span>
        </button>
      </div>

      <!-- 搜索结果提示 -->
      <div class="search-info" v-if="searchQuery">
        <span class="search-icon">🔍</span>
        搜索 <span class="search-highlight">{{ searchQuery }}</span>，找到 <span class="count-highlight">{{ movieStore.total }}</span> 部电影
      </div>

      <!-- 骨架屏加载 -->
      <div v-if="movieStore.loading" class="movie-grid">
        <SkeletonCard v-for="i in 8" :key="i" :count="1" />
      </div>

      <!-- 电影网格 -->
      <div v-else-if="movieStore.list.length" class="movie-grid">
        <div
          v-for="(movie, idx) in movieStore.list"
          :key="movie.id"
          class="movie-card"
          @click="$router.push(`/detail/${movie.id}`)"
          :style="{ animationDelay: `${idx * 0.05}s` }"
        >
          <div class="movie-card-img-wrap">
            <img
              :src="getMoviePoster(movie.title, movie.posterPath)"
              :alt="movie.title"
            />
            <div class="movie-card-overlay">
              <n-button type="error" size="small" :disabled="!isBookable(movie)">
                <template #icon>
                  <n-icon><TicketOutline /></n-icon>
                </template>
                {{ isBookable(movie) ? '立即购票' : '查看详情' }}
              </n-button>
            </div>

            <!-- 热映标签 -->
            <div class="card-badge" :class="runBadge(movie).cls">{{ runBadge(movie).text }}</div>

            <!-- 评分标签 -->
            <div class="card-rating" v-if="movie.rating">
              <span class="star">⭐</span>
              <span class="rating-value">{{ movie.rating }}</span>
            </div>
          </div>

          <div class="movie-card-body">
            <h4 class="movie-card-title">{{ movie.title }}</h4>
            <div class="card-meta">
              <span class="card-genre">{{ movie.genre || '未分类' }}</span>
              <span class="card-dot">·</span>
              <span class="card-duration">{{ movie.duration || 120 }}分钟</span>
            </div>
            <div class="card-bottom">
              <span v-if="isBookable(movie)" class="card-price">
                <span class="price-currency">¥</span>
                <span class="price-num">{{ Number(movie.price || 0).toFixed(0) }}</span>
              </span>
              <span v-else-if="movie.runStatus === 'UPCOMING'" class="card-coming">
                {{ formatRunDate(movie.runStart) }} 上映
              </span>
              <span v-else class="card-noshow">暂无排期</span>
              <span class="card-cta">查看详情 →</span>
            </div>
          </div>
        </div>
      </div>

      <!-- 空状态 -->
      <div v-else class="empty-state">
        <div class="empty-icon">{{ searchQuery ? '🔍' : '🎬' }}</div>
        <h3 class="empty-title">{{ searchQuery ? '未找到相关电影' : (activeRun === 'offline' ? '片库暂无影片' : '该档期暂无影片') }}</h3>
        <p class="empty-desc">{{ searchQuery ? '请尝试其他关键词' : (activeRun === 'offline' ? '已下映影片会归档在这里' : '换个档期或分类看看') }}</p>
      </div>

      <!-- 分页 -->
      <div v-if="movieStore.total > movieStore.pageSize" class="pagination-wrap">
        <n-pagination
          v-model:page="movieStore.currentPage"
          :page-size="movieStore.pageSize"
          :item-count="movieStore.total"
          @update:page="loadPage"
          class="home-pagination"
        />
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, watch } from 'vue'
import { useDebounceFn } from '@vueuse/core'
import { SearchOutline, TicketOutline } from '@vicons/ionicons5'
import api from '@/utils/api'
import { getMoviePoster, getHeroPoster } from '@/utils/poster'
import { useMovieStore } from '@/stores/movies'
import { useAuthStore } from '@/stores/auth'
import SkeletonCard from '@/components/common/SkeletonCard.vue'

const movieStore = useMovieStore()
const auth = useAuthStore()

const recommendations = ref([])
const personalized = ref(localStorage.getItem('rec.personalized') !== 'false')
const recStrategy = computed(() => recommendations.value[0]?.strategy || '')

// 冷启动不做类型问卷：没有足够记录就直接走全站热门，有记录才展示个性化
const recTitle = computed(() => {
  if (!personalized.value || recStrategy.value === 'cold') return '🔥 热门推荐'
  return '✨ 为你推荐'
})
const recSubtitle = computed(() => {
  if (!personalized.value) return '已关闭个性化，按全站热度排序'
  if (recStrategy.value === 'cold') {
    return auth.isLoggedIn ? '观影记录还不多，先看看大家最近在看什么' : '按近一年全站热度排序'
  }
  return '根据你的观影、收藏与购票记录生成'
})

const allMovies = ref([])
const activeRun = ref('showing')
const runTabs = [
  { label: '正在热映', value: 'showing' },
  { label: '即将上映', value: 'upcoming' },
  { label: '已下映片库', value: 'offline' },
  { label: '全部影片', value: 'all' }
]
const RUN_BADGE = {
  SHOWING: { text: '🔥 热映', cls: 'hot' },
  ENDING: { text: '⏳ 即将下映', cls: 'ending' },
  UPCOMING: { text: '🎬 待映', cls: 'upcoming' },
  OFFLINE: { text: '📼 已下映', cls: 'offline' }
}
function runBadge(movie) {
  return RUN_BADGE[movie.runStatus] || RUN_BADGE.OFFLINE
}
function isBookable(movie) {
  return movie.runStatus === 'SHOWING' || movie.runStatus === 'ENDING'
}
function formatRunDate(date) {
  if (!date) return ''
  const [, month, day] = String(date).split('-')
  return `${Number(month)}月${Number(day)}日`
}
const activeGenre = ref('全部')
const currentSlide = ref(0)
const searchInput = ref('')
const searchQuery = ref('')
const sortBy = ref('hot')
const genreOptions = ref([])

const debouncedSearch = useDebounceFn((val) => {
  searchQuery.value = val
  // 搜索默认查全库，避免当前停在“正在热映”时搜不到已下映/待映影片
  if (String(val).trim()) activeRun.value = 'all'
  movieStore.currentPage = 1
  loadPage()
}, 300)

watch(searchInput, (val) => {
  debouncedSearch(val)
})

const genres = [
  { value: '全部', label: '全部', icon: '🎬' },
  { value: '动作', label: '动作', icon: '💥' },
  { value: '科幻', label: '科幻', icon: '🚀' },
  { value: '奇幻', label: '奇幻', icon: '✨' },
  { value: '剧情', label: '剧情', icon: '📖' },
  { value: '喜剧', label: '喜剧', icon: '😂' },
  { value: '犯罪', label: '犯罪', icon: '🔍' },
  { value: '冒险', label: '冒险', icon: '🗺️' },
  { value: '动画', label: '动画', icon: '🎨' },
  { value: '爱情', label: '爱情', icon: '💕' }
]

const genreSelectOptions = computed(() => {
  if (genreOptions.value.length) {
    return [{ label: '全部类型', value: '全部' }, ...genreOptions.value.map(g => ({ label: g, value: g }))]
  }
  return genres.map(g => ({ label: g.label, value: g.value }))
})

const sortOptions = [
  { label: '热度排序', value: 'hot' },
  { label: '价格最低', value: 'price_asc' },
  { label: '价格最高', value: 'price_desc' },
  { label: '时长排序', value: 'duration' }
]

const featuredMovies = computed(() => {
  // 轮播只放当前在映/待映影片，避免把已下映老片当成「正在热映」
  const pool = allMovies.value.filter(
    (m) => m.runStatus === 'SHOWING' || m.runStatus === 'ENDING' || m.runStatus === 'UPCOMING'
  )
  const rank = (m) => (m.runStatus === 'SHOWING' || m.runStatus === 'ENDING' ? 0 : 1)
  const sorted = [...pool].sort(
    (a, b) => rank(a) - rank(b) || String(b.releaseDate || '').localeCompare(String(a.releaseDate || ''))
  )
  return sorted.length ? sorted.slice(0, 5) : allMovies.value.slice(0, 5)
})

async function loadHeroMovies() {
  try {
    // 片库已扩到 200+，单页取不全，分页拉完再从中挑轮播片
    const all = []
    for (let p = 1; p <= 5; p++) {
      const res = await api.get('/movies', { params: { page: p, size: 100 } })
      const recs = res.data?.records || []
      all.push(...recs)
      if (recs.length < 100) break
    }
    allMovies.value = all
  } catch { /* handled */ }
}

async function loadPage() {
  const params = {}
  if (searchQuery.value.trim()) params.keyword = searchQuery.value.trim()
  if (activeGenre.value && activeGenre.value !== '全部') params.genre = activeGenre.value
  if (activeRun.value && activeRun.value !== 'all') params.status = activeRun.value
  if (sortBy.value === 'price_asc') params.sort = 'price_asc'
  else if (sortBy.value === 'price_desc') params.sort = 'price_desc'
  else if (sortBy.value === 'duration') params.sort = 'duration'
  await movieStore.fetchMovies(params)
}

function setRun(val) {
  activeRun.value = val
  movieStore.currentPage = 1
  loadPage()
}

function setGenre(val) {
  activeGenre.value = val
  movieStore.currentPage = 1
  loadPage()
}

function onGenreChange() {
  movieStore.currentPage = 1
  loadPage()
}

function onSortChange() {
  movieStore.currentPage = 1
  loadPage()
}

async function loadGenres() {
  try {
    const res = await api.get('/genres')
    genreOptions.value = res.data || []
  } catch { /* fallback to preset genres */ }
}

async function loadRecommendations() {
  try {
    const res = await api.get('/recommendations', {
      params: { limit: 8, personalized: personalized.value },
    })
    recommendations.value = res.data || []
  } catch (e) {
    console.error('加载推荐失败', e)
  }
}

function onPersonalizedChange() {
  localStorage.setItem('rec.personalized', String(personalized.value))
  loadRecommendations()
}

onMounted(async () => {
  await Promise.all([loadHeroMovies(), loadPage(), loadGenres()])
  if (!auth.fetched) await auth.fetchMe()
  loadRecommendations()
})
</script>

<style scoped>
.home {
  position: relative;
  background: #0f0f0f;
  z-index: 2;
  min-height: 100vh;
}

/* Hero Banner */
.hero-banner {
  position: relative;
  width: 100%;
  height: 620px;
  overflow: hidden;
}

.hero-carousel {
  position: absolute;
  inset: 0;
  z-index: 0;
  height: 100%;
}

.hero-carousel :deep(.n-carousel__arrow) {
  width: 48px;
  height: 48px;
  border-radius: 50%;
  background: rgba(0, 0, 0, 0.5);
  backdrop-filter: blur(4px);
  border: 1px solid rgba(255, 255, 255, 0.15);
  transition: all 0.3s;
  z-index: 6;
}

.hero-carousel :deep(.n-carousel__arrow:hover) {
  background: rgba(229, 9, 20, 0.8);
  transform: scale(1.1);
}

.hero-carousel :deep(.n-carousel__dots) {
  bottom: 24px;
}

.hero-carousel :deep(.n-carousel__dot) {
  width: 40px;
  height: 4px;
  border-radius: 2px;
  background: rgba(255, 255, 255, 0.3);
  transition: all 0.3s;
}

.hero-carousel :deep(.n-carousel__dot.is-active) {
  background: #e50914;
  width: 60px;
}

.hero-slide {
  position: relative;
  height: 620px;
}

.hero-bg {
  position: absolute;
  inset: 0;
  z-index: 0;
}

.hero-bg img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  object-position: center 20%;
  image-rendering: auto;
}

.hero-overlay {
  position: absolute;
  inset: 0;
  z-index: 1;
  background: linear-gradient(
    90deg,
    rgba(15, 15, 15, 0.9) 0%,
    rgba(15, 15, 15, 0.7) 35%,
    rgba(15, 15, 15, 0.4) 55%,
    rgba(15, 15, 15, 0.8) 100%
  );
}

.hero-content-wrapper {
  position: relative;
  z-index: 3;
  height: 100%;
  max-width: 1280px;
  margin: 0 auto;
  padding: 0 24px;
  display: flex;
  align-items: center;
  gap: 60px;
}

.hero-left {
  flex-shrink: 0;
}

.hero-poster-wrap {
  position: relative;
  width: 320px;
  border-radius: 16px;
  overflow: hidden;
  box-shadow: 0 20px 60px rgba(0, 0, 0, 0.6);
}

.hero-poster {
  width: 100%;
  aspect-ratio: 2/3;
  object-fit: cover;
  display: block;
}

.hot-badge {
  position: absolute;
  top: 12px;
  right: 12px;
  background: linear-gradient(135deg, #e50914, #ff4d4d);
  color: white;
  padding: 6px 14px;
  border-radius: 20px;
  font-size: 13px;
  font-weight: 600;
  box-shadow: 0 4px 12px rgba(229, 9, 20, 0.4);
}

.hero-right {
  flex: 1;
  max-width: 600px;
}

.hero-title {
  font-family: var(--font-heading);
  font-size: 52px;
  font-weight: 800;
  color: #fff;
  margin-bottom: 16px;
  text-shadow: 0 4px 20px rgba(0, 0, 0, 0.8);
  letter-spacing: 1px;
  line-height: 1.2;
}

.hero-meta-tags {
  display: flex;
  gap: 12px;
  margin-bottom: 20px;
  flex-wrap: wrap;
}

.meta-tag {
  background: rgba(255, 255, 255, 0.12);
  border: 1px solid rgba(255, 255, 255, 0.15);
  padding: 6px 14px;
  border-radius: 20px;
  font-size: 13px;
  color: rgba(255, 255, 255, 0.9);
  backdrop-filter: blur(4px);
}

.hero-desc {
  color: rgba(255, 255, 255, 0.8);
  font-size: 16px;
  line-height: 1.7;
  margin-bottom: 32px;
  text-shadow: 0 2px 8px rgba(0, 0, 0, 0.5);
}

.hero-bottom {
  display: flex;
  align-items: center;
  gap: 24px;
}

.hero-price-wrap {
  display: flex;
  align-items: baseline;
  gap: 6px;
}

.price-label {
  color: rgba(255, 255, 255, 0.6);
  font-size: 14px;
}

.price-value {
  color: #ff9f1c;
  font-size: 44px;
  font-weight: 800;
  text-shadow: 0 2px 8px rgba(0, 0, 0, 0.5);
}

.price-suffix {
  color: rgba(255, 255, 255, 0.7);
  font-size: 16px;
}

.hero-cta {
  padding: 14px 48px;
  font-size: 1rem;
  font-weight: 600;
  border-radius: 12px;
  box-shadow: 0 8px 24px rgba(229, 9, 20, 0.4);
  transition: all 0.3s;
}

.hero-cta:hover {
  transform: translateY(-2px);
  box-shadow: 0 12px 32px rgba(229, 9, 20, 0.5);
}

/* Main Content */
.main-content {
  max-width: 1280px;
  margin: 0 auto;
  padding: 48px 24px;
  position: relative;
  z-index: 1;
}

.section-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  margin-bottom: 32px;
  flex-wrap: wrap;
  gap: 24px;
}

.header-left {
  flex: 1;
  min-width: 0;
}

.section-title {
  font-size: 28px;
  font-weight: 700;
  color: #fff;
  margin: 0 0 8px 0;
}

.search-filter-wrap {
  display: flex;
  gap: 12px;
  align-items: center;
}

.search-bar {
  width: 320px;
}

.search-bar :deep(.n-input) {
  --n-height: 44px;
  background: rgba(255, 255, 255, 0.06);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 12px;
  transition: all 0.3s;
}

.search-bar :deep(.n-input:hover) {
  background: rgba(255, 255, 255, 0.08);
  border-color: rgba(229, 9, 20, 0.3);
}

.search-bar :deep(.n-input-focus) {
  background: rgba(255, 255, 255, 0.08);
  border-color: #e50914;
  box-shadow: 0 0 0 3px rgba(229, 9, 20, 0.15);
}

/* Genre Tabs */
.run-tabs {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 18px;
}

.run-btn {
  background: transparent;
  border: 1px solid rgba(255, 255, 255, 0.12);
  color: rgba(255, 255, 255, 0.72);
  padding: 8px 18px;
  border-radius: 8px;
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
  transition: all 0.2s;
}

.run-btn:hover {
  color: #fff;
  border-color: rgba(229, 9, 20, 0.55);
}

.run-btn.active {
  background: rgba(229, 9, 20, 0.16);
  border-color: #e50914;
  color: #ff5a63;
}

.run-tip {
  margin-left: auto;
  font-size: 12px;
  color: rgba(255, 255, 255, 0.36);
}

.genre-tabs {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 32px;
}

.genre-btn {
  background: rgba(255, 255, 255, 0.04);
  border: 1px solid rgba(255, 255, 255, 0.08);
  color: rgba(255, 255, 255, 0.75);
  padding: 10px 18px;
  border-radius: 24px;
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
  transition: all 0.25s;
  display: flex;
  align-items: center;
  gap: 6px;
}

.genre-btn:hover {
  border-color: rgba(229, 9, 20, 0.5);
  color: #fff;
  background: rgba(229, 9, 20, 0.08);
  transform: translateY(-1px);
}

.genre-btn:active {
  transform: scale(0.98);
}

.genre-btn.active {
  background: linear-gradient(135deg, #e50914, #c40812);
  border-color: transparent;
  color: #fff;
  box-shadow: 0 6px 16px rgba(229, 9, 20, 0.35);
}

.genre-icon {
  font-size: 16px;
}

/* Search Info */
.search-info {
  background: rgba(255, 159, 28, 0.1);
  border: 1px solid rgba(255, 159, 28, 0.2);
  padding: 12px 20px;
  border-radius: 12px;
  margin-bottom: 28px;
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 14px;
  color: rgba(255, 255, 255, 0.85);
}

.search-icon {
  font-size: 18px;
}

.search-highlight,
.count-highlight {
  color: #ff9f1c;
  font-weight: 600;
}

/* Movie Grid */
.movie-grid {
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  gap: 24px;
}

.movie-card {
  cursor: pointer;
  border-radius: 16px;
  overflow: hidden;
  background: #1a1a1a;
  border: 1px solid rgba(255, 255, 255, 0.06);
  transition: all 0.35s cubic-bezier(0.4, 0, 0.2, 1);
  animation: fadeInUp 0.5s forwards;
}

@keyframes fadeInUp {
  from {
    opacity: 0;
    transform: translateY(20px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

.movie-card:hover {
  transform: translateY(-10px);
  box-shadow: 0 16px 48px rgba(229, 9, 20, 0.2), 0 8px 24px rgba(0, 0, 0, 0.3);
  border-color: rgba(229, 9, 20, 0.3);
  background: linear-gradient(180deg, #1a1a1a 0%, #161616 100%);
}

.movie-card:active {
  transform: translateY(-6px) scale(0.99);
}

.movie-card-img-wrap {
  position: relative;
  width: 100%;
  aspect-ratio: 2/3;
  overflow: hidden;
}

.movie-card-img-wrap img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  transition: transform 0.5s;
}

.movie-card:hover .movie-card-img-wrap img {
  transform: scale(1.08);
}

.movie-card-overlay {
  position: absolute;
  inset: 0;
  background: linear-gradient(180deg, rgba(0, 0, 0, 0.1) 0%, rgba(0, 0, 0, 0.7) 100%);
  display: flex;
  align-items: center;
  justify-content: center;
  opacity: 0;
  transition: opacity 0.3s;
}

.movie-card:hover .movie-card-overlay {
  opacity: 1;
}

.card-badge {
  position: absolute;
  top: 10px;
  left: 10px;
  background: linear-gradient(135deg, #e50914, #ff4d4d);
  color: white;
  padding: 4px 10px;
  border-radius: 8px;
  font-size: 11px;
  font-weight: 600;
  z-index: 2;
  box-shadow: 0 4px 10px rgba(229, 9, 20, 0.35);
}

.card-rating {
  position: absolute;
  top: 10px;
  right: 10px;
  background: rgba(0, 0, 0, 0.7);
  backdrop-filter: blur(4px);
  color: white;
  padding: 5px 10px;
  border-radius: 8px;
  font-size: 12px;
  font-weight: 700;
  display: flex;
  align-items: center;
  gap: 4px;
  z-index: 2;
  border: 1px solid rgba(255, 255, 255, 0.1);
}

.star {
  font-size: 14px;
}

.rating-value {
  color: #ff9f1c;
}

.movie-card-body {
  padding: 14px 16px 16px;
}

.movie-card-title {
  font-size: 16px;
  font-weight: 700;
  color: #fff;
  margin: 0 0 8px 0;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.card-meta {
  display: flex;
  align-items: center;
  gap: 4px;
  margin-bottom: 12px;
  color: rgba(255, 255, 255, 0.5);
  font-size: 12px;
}

.card-genre {
  color: rgba(255, 255, 255, 0.55);
}

.card-dot {
  color: rgba(255, 255, 255, 0.2);
}

.card-duration {
  color: rgba(255, 255, 255, 0.45);
}

.card-bottom {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.card-price {
  display: flex;
  align-items: baseline;
  gap: 2px;
}

.price-currency {
  color: #ff9f1c;
  font-size: 13px;
  font-weight: 600;
}

.price-num {
  color: #ff9f1c;
  font-size: 22px;
  font-weight: 800;
}

.card-cta {
  color: rgba(255, 255, 255, 0.5);
  font-size: 13px;
  transition: color 0.2s;
}

.movie-card:hover .card-cta {
  color: #e50914;
}

/* Pagination */
.pagination-wrap {
  display: flex;
  justify-content: center;
  margin-top: 48px;
}

.home-pagination :deep(.n-pagination-item) {
  color: rgba(255, 255, 255, 0.7);
}

.home-pagination :deep(.n-pagination-item.n-pagination-item--active) {
  background: #e50914;
  border-color: #e50914;
  color: #fff;
}

/* Empty State */
.empty-state {
  text-align: center;
  padding: 100px 20px;
}

.empty-icon {
  font-size: 64px;
  margin-bottom: 20px;
  opacity: 0.7;
}

.empty-title {
  font-size: 20px;
  color: rgba(255, 255, 255, 0.8);
  margin: 0 0 8px 0;
  font-weight: 600;
}

.empty-desc {
  color: rgba(255, 255, 255, 0.5);
  font-size: 14px;
  margin: 0;
}

/* Responsive */
@media (max-width: 1200px) {
  .hero-banner,
  .hero-slide {
    height: 540px;
  }

  .movie-grid {
    grid-template-columns: repeat(4, 1fr);
    gap: 20px;
  }

  .hero-content-wrapper {
    gap: 48px;
  }

  .hero-poster-wrap {
    width: 280px;
  }

  .hero-title {
    font-size: 42px;
  }

  .price-value {
    font-size: 38px;
  }
}

@media (max-width: 992px) {
  .hero-banner,
  .hero-slide {
    height: 420px;
  }

  .hero-content-wrapper {
    flex-direction: column;
    text-align: center;
    padding-top: 80px;
  }

  .hero-poster-wrap {
    width: 160px;
  }

  .hero-right {
    max-width: 100%;
  }

  .hero-title {
    font-size: 28px;
  }

  .hero-meta-tags {
    justify-content: center;
  }

  .hero-bottom {
    justify-content: center;
  }

  .movie-grid {
    grid-template-columns: repeat(3, 1fr);
  }

  .search-filter-wrap {
    width: 100%;
  }

  .search-bar {
    flex: 1;
  }

  .section-header {
    flex-direction: column;
    align-items: flex-start;
  }
}

@media (max-width: 768px) {
  .hero-banner,
  .hero-slide {
    height: 380px;
  }

  .hero-poster-wrap {
    width: 140px;
  }

  .hero-title {
    font-size: 24px;
  }

  .price-value {
    font-size: 28px;
  }

  .movie-grid {
    grid-template-columns: repeat(2, 1fr);
    gap: 16px;
  }

  .run-tabs {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 18px;
}

.run-btn {
  background: transparent;
  border: 1px solid rgba(255, 255, 255, 0.12);
  color: rgba(255, 255, 255, 0.72);
  padding: 8px 18px;
  border-radius: 8px;
  font-size: 14px;
  font-weight: 500;
  cursor: pointer;
  transition: all 0.2s;
}

.run-btn:hover {
  color: #fff;
  border-color: rgba(229, 9, 20, 0.55);
}

.run-btn.active {
  background: rgba(229, 9, 20, 0.16);
  border-color: #e50914;
  color: #ff5a63;
}

.run-tip {
  margin-left: auto;
  font-size: 12px;
  color: rgba(255, 255, 255, 0.36);
}

.genre-tabs {
    gap: 8px;
  }

  .genre-btn {
    padding: 8px 14px;
    font-size: 13px;
  }

  .main-content {
    padding: 32px 16px;
  }
}

@media (max-width: 576px) {
  .hero-banner,
  .hero-slide {
    height: 340px;
  }

  .search-filter-wrap {
    flex-direction: column;
  }

  .search-bar {
    width: 100%;
  }

  .search-filter-wrap .n-select {
    width: 100% !important;
  }

  .section-title {
    font-size: 22px;
  }

  .movie-grid {
    grid-template-columns: repeat(2, 1fr);
  }

  .hero-cta {
    padding: 12px 36px;
  }
}
</style>

<style scoped>
/* ---------- 个性化推荐 ---------- */
.rec-section {
  padding: 34px 48px 6px;
  max-width: 1440px;
  margin: 0 auto;
}

.rec-head {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}

.rec-title {
  margin: 0 0 5px;
  font-size: 1.4rem;
  color: #fff;
}

.rec-actions {
  display: flex;
  align-items: center;
  gap: 16px;
}

.rec-switch {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 0.78rem;
  color: #9a9a9a;
  cursor: pointer;
  user-select: none;
}

.rec-switch input {
  accent-color: #e50914;
  cursor: pointer;
}

.rec-more {
  color: #e50914;
  font-size: 0.85rem;
  text-decoration: none;
  white-space: nowrap;
}

.rec-more:hover {
  text-decoration: underline;
}

.rec-sub {
  margin: 0;
  font-size: 0.78rem;
  color: #8c8c8c;
}

.rec-row {
  display: grid;
  grid-template-columns: repeat(8, minmax(0, 1fr));
  gap: 14px;
}

.rec-card {
  cursor: pointer;
  transition: transform 0.2s;
}

.rec-card:hover {
  transform: translateY(-3px);
}

.rec-poster {
  position: relative;
  border-radius: 8px;
  overflow: hidden;
  aspect-ratio: 5 / 7;
  background: #1a1a1a;
}

.rec-poster img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.rec-score {
  position: absolute;
  top: 7px;
  right: 7px;
  padding: 2px 7px;
  border-radius: 10px;
  background: rgba(0, 0, 0, 0.72);
  color: #ff5a63;
  font-size: 0.72rem;
  font-weight: 700;
  backdrop-filter: blur(4px);
}

.rec-score i {
  font-style: normal;
  font-size: 0.6rem;
  margin-left: 1px;
}

.rec-name {
  margin-top: 8px;
  font-size: 0.85rem;
  color: #f0f0f0;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.rec-genre {
  margin-top: 2px;
  font-size: 0.72rem;
  color: #7f7f7f;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.rec-reason {
  margin-top: 3px;
  font-size: 0.7rem;
  line-height: 1.35;
  color: #c9565c;
  min-height: 2.7em;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

@media (max-width: 1100px) {
  .rec-row { grid-template-columns: repeat(4, minmax(0, 1fr)); }
}

@media (max-width: 640px) {
  .rec-section { padding: 24px 20px 4px; }
  .rec-row { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}
</style>
