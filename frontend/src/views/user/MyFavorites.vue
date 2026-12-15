<template>
  <div class="favorites-page">
    <div class="page-header">
      <h2 class="page-title">💖 我的收藏</h2>
      <div class="fav-tabs">
        <button
          type="button"
          :class="{ active: activeTab === 'movies' }"
          @click="switchTab('movies')"
        >
          电影 <span class="tab-count">{{ pagination.itemCount }}</span>
        </button>
        <button
          type="button"
          :class="{ active: activeTab === 'posts' }"
          @click="switchTab('posts')"
        >
          影迷圈帖子 <span class="tab-count">{{ postTotal }}</span>
        </button>
      </div>
    </div>

    <template v-if="activeTab === 'movies'">
      <div v-if="loading" class="loading-container">
        <n-spin size="large" />
      </div>

      <div v-else-if="movies.length === 0" class="empty-state">
        <div class="empty-icon">🎬</div>
        <h3 class="empty-title">暂无收藏</h3>
        <n-button type="primary" @click="$router.push('/')">去发现</n-button>
      </div>

      <div v-else class="movie-grid">
        <div
          v-for="(movie, index) in movies"
          :key="movie.id"
          class="movie-card"
          @click="goToDetail(movie.id)"
        >
          <div class="movie-card-img-wrap">
            <img
              :src="getMoviePoster(movie.title, movie.posterPath)"
              :alt="movie.title"
            />
            <div class="movie-card-overlay">
              <n-button type="primary" size="small">
                查看详情
              </n-button>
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
              <span class="card-price">
                <span class="price-currency">¥</span>
                <span class="price-num">{{ Number(movie.price || 0).toFixed(0) }}</span>
              </span>
              <n-button
                type="error"
                size="small"
                text
                @click.stop="removeFromFavorites(movie.id)"
              >
                取消收藏
              </n-button>
            </div>
          </div>
        </div>
      </div>

      <div v-if="movies.length > 0" class="pagination-wrap">
        <n-pagination
          v-model:page="pagination.page"
          v-model:page-size="pagination.pageSize"
          :item-count="pagination.itemCount"
          :page-sizes="[12, 24, 48]"
          show-size-picker
          show-quick-jumper
          @update:page="loadFavorites"
          @update:page-size="loadFavorites"
        />
      </div>
    </template>

    <template v-else>
      <div v-if="postLoading" class="loading-container">
        <n-spin size="large" />
      </div>

      <div v-else-if="posts.length === 0" class="empty-state">
        <div class="empty-icon">📝</div>
        <h3 class="empty-title">还没有收藏的帖子</h3>
        <p class="empty-desc">在影迷圈看到好帖，点收藏就会出现在这里</p>
        <n-button type="primary" @click="$router.push('/forum')">去影迷圈</n-button>
      </div>

      <div v-else class="post-list">
        <ForumPostCard
          v-for="post in posts"
          :key="post.id"
          :post="post"
          show-unfavorite
          @unfavorite="removePostFavorite"
        />
      </div>

      <div ref="postSentinel" class="load-sentinel">
        <span v-if="postLoadingMore">加载中…</span>
      </div>
    </template>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted, nextTick, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import api from '@/utils/api'
import { getMoviePoster } from '@/utils/poster'
import { useMessage } from 'naive-ui'
import { useInfiniteScroll } from '@/composables/useInfiniteScroll'
import ForumPostCard from '@/components/forum/ForumPostCard.vue'

const route = useRoute()
const router = useRouter()
const message = useMessage()

const activeTab = ref(route.query.tab === 'posts' ? 'posts' : 'movies')

const movies = ref([])
const loading = ref(false)

const pagination = reactive({
  page: 1,
  pageSize: 12,
  itemCount: 0
})

const posts = ref([])
const postTotal = ref(0)
const postPage = ref(1)
const postHasMore = ref(false)
const postLoading = ref(false)
const postLoadingMore = ref(false)

const { sentinel: postSentinel } = useInfiniteScroll(
  () => activeTab.value === 'posts' && postHasMore.value && !postLoading.value && !postLoadingMore.value,
  () => fetchPosts(postPage.value + 1),
)

watch(() => route.query.tab, (val) => {
  const next = val === 'posts' ? 'posts' : 'movies'
  if (next === activeTab.value) return
  activeTab.value = next
  if (next === 'posts' && !posts.value.length) fetchPosts(1)
})

watch(posts, async () => {
  await nextTick()
  if (!postHasMore.value || postLoading.value || postLoadingMore.value) return
  const el = postSentinel.value
  if (el && el.getBoundingClientRect().top < window.innerHeight) {
    fetchPosts(postPage.value + 1)
  }
})

async function loadFavorites() {
  loading.value = true
  try {
    const res = await api.get('/favorites', {
      params: {
        page: pagination.page,
        size: pagination.pageSize
      }
    })
    movies.value = res.data?.records || []
    pagination.itemCount = res.data?.total || 0
  } catch (error) {
    console.error('加载收藏失败:', error)
    message.error('加载收藏失败')
  } finally {
    loading.value = false
  }
}

async function fetchPosts(target) {
  if (target === 1) postLoading.value = true
  else postLoadingMore.value = true
  try {
    const res = await api.get('/forum/favorites', { params: { page: target, size: 10 } })
    const data = res.data || {}
    const records = data.records || []
    posts.value = target === 1 ? records : posts.value.concat(records)
    postPage.value = target
    postHasMore.value = !!data.hasMore
    if (data.total != null) postTotal.value = data.total
  } catch (error) {
    console.error('加载帖子收藏失败:', error)
    if (target === 1) posts.value = []
  } finally {
    postLoading.value = false
    postLoadingMore.value = false
  }
}

async function loadPostTotal() {
  try {
    const res = await api.get('/forum/favorites', { params: { page: 1, size: 1 } })
    postTotal.value = res.data?.total || 0
  } catch { /* silent */ }
}

function switchTab(next) {
  if (activeTab.value === next) return
  activeTab.value = next
  router.replace({
    path: '/account/favorites',
    query: next === 'posts' ? { tab: 'posts' } : {},
  })
  if (next === 'posts' && !posts.value.length) {
    fetchPosts(1)
  }
}

async function removeFromFavorites(movieId) {
  try {
    await api.delete('/favorites/' + movieId)
    message.success('已取消收藏')
    window.dispatchEvent(new Event('account:refresh'))
    await loadFavorites()
  } catch (error) {
    console.error('取消收藏失败:', error)
    message.error('取消收藏失败')
  }
}

async function removePostFavorite(post) {
  try {
    await api.post(`/forum/posts/${post.id}/favorite`)
    posts.value = posts.value.filter((item) => item.id !== post.id)
    postTotal.value = Math.max(0, postTotal.value - 1)
    window.dispatchEvent(new Event('account:refresh'))
    message.success('已取消收藏')
  } catch {
    message.error('取消收藏失败')
  }
}

function goToDetail(movieId) {
  router.push('/detail/' + movieId)
}

onMounted(() => {
  loadFavorites()
  loadPostTotal()
  if (activeTab.value === 'posts') {
    fetchPosts(1)
  }
})
</script>

<style scoped>
.favorites-page {
  max-width: 1280px;
  margin: 0 auto;
  padding: 32px 24px;
}

.page-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  margin-bottom: 32px;
}

.page-title {
  font-size: 28px;
  font-weight: 800;
  color: var(--color-text);
  margin: 0;
}

.fav-tabs {
  display: flex;
  gap: 6px;
  padding: 4px;
  border: 1px solid var(--color-border);
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.02);
}

.fav-tabs button {
  border: none;
  background: transparent;
  color: var(--color-text-muted);
  padding: 6px 14px;
  border-radius: 999px;
  font-size: 0.84rem;
  cursor: pointer;
  transition: all 0.2s;
}

.fav-tabs button:hover {
  color: var(--color-text);
}

.fav-tabs button.active {
  background: #e50914;
  color: #fff;
}

.tab-count {
  margin-left: 4px;
  font-size: 0.76rem;
  opacity: 0.85;
}

.empty-desc {
  margin: 0 0 18px;
  color: var(--color-text-muted);
  font-size: 0.86rem;
}

.post-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.load-sentinel {
  height: 28px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--color-text-muted);
  font-size: 0.75rem;
}

.loading-container {
  display: flex;
  justify-content: center;
  align-items: center;
  padding: 100px 0;
}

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


.movie-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 24px;
}

.movie-card {
  cursor: pointer;
  border-radius: 16px;
  overflow: hidden;
  background: #1a1a1a;
  border: 1px solid rgba(255, 255, 255, 0.06);
  transition: all 0.35s cubic-bezier(0.4, 0, 0.2, 1);
}

.movie-card:hover {
  transform: translateY(-8px);
  box-shadow: 0 16px 48px rgba(229, 9, 20, 0.2), 0 8px 24px rgba(0, 0, 0, 0.3);
  border-color: rgba(229, 9, 20, 0.3);
}

.movie-card:active {
  transform: translateY(-4px) scale(0.99);
}

.movie-card-img-wrap {
  position: relative;
  width: 100%;
  aspect-ratio: 2 / 3;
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

.pagination-wrap {
  display: flex;
  justify-content: flex-end;
  margin-top: 32px;
}

@media (max-width: 1200px) {
  .movie-grid {
    grid-template-columns: repeat(3, 1fr);
    gap: 20px;
  }
}

@media (max-width: 992px) {
  .movie-grid {
    grid-template-columns: repeat(2, 1fr);
  }
}

@media (max-width: 768px) {
  .favorites-page {
    padding: 24px 16px;
  }
  .movie-grid {
    gap: 16px;
  }
}
</style>
