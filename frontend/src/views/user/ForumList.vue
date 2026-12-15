<template>
  <div class="forum-page">
    <header class="forum-head">
      <div class="head-left">
        <h1>影迷圈</h1>
        <button v-if="filterMovie" class="filter-chip" type="button" @click="clearFilter">
          只看《{{ filterMovie.title }}》 ✕
        </button>
      </div>
      <div class="head-actions">
        <router-link v-if="auth.isLoggedIn" :to="`/u/${auth.user.id}`" class="fav-link">我的主页</router-link>
        <router-link v-if="auth.isLoggedIn" to="/account/favorites?tab=posts" class="fav-link">我的收藏</router-link>
        <n-button v-if="auth.isLoggedIn" type="error" @click="goCreate">发帖</n-button>
        <n-button v-else secondary @click="$router.push('/login')">登录后发帖</n-button>
      </div>
    </header>

    <div v-if="loading" class="forum-skeleton">
      <div v-for="i in 3" :key="i" class="sk-card">
        <span class="sk-line short" />
        <span class="sk-line" />
        <span class="sk-line mid" />
      </div>
    </div>

    <div v-else-if="!posts.length" class="forum-empty">
      <p>还没有帖子</p>
      <n-button v-if="auth.isLoggedIn" type="error" @click="goCreate">发第一帖</n-button>
    </div>

    <div v-else class="post-list">
      <ForumPostCard v-for="post in posts" :key="post.id" :post="post" />
    </div>

    <div ref="sentinel" class="load-sentinel">
      <span v-if="loadingMore">加载中…</span>
    </div>
  </div>
</template>

<script setup>
import { nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import api from '@/utils/api'
import { useAuthStore } from '@/stores/auth'
import { useInfiniteScroll } from '@/composables/useInfiniteScroll'
import ForumPostCard from '@/components/forum/ForumPostCard.vue'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

const posts = ref([])
const page = ref(1)
const hasMore = ref(false)
const loading = ref(true)
const loadingMore = ref(false)
const filterMovie = ref(null)
const movieId = ref(Number(route.query.movieId) || null)

const { sentinel } = useInfiniteScroll(
  () => hasMore.value && !loading.value && !loadingMore.value,
  () => fetchPosts(page.value + 1),
)

onMounted(async () => {
  if (movieId.value) {
    try {
      const res = await api.get(`/movies/${movieId.value}`)
      filterMovie.value = res.data
    } catch (e) {
      movieId.value = null
    }
  }
  await fetchPosts(1)
})

watch(posts, async () => {
  await nextTick()
  if (!hasMore.value || loading.value || loadingMore.value) return
  const el = sentinel.value
  if (el && el.getBoundingClientRect().top < window.innerHeight) {
    fetchPosts(page.value + 1)
  }
})

async function fetchPosts(target) {
  if (target === 1) loading.value = true
  else loadingMore.value = true
  try {
    const res = await api.get('/forum/posts', {
      params: { page: target, size: 10, movieId: movieId.value || undefined },
    })
    const data = res.data || {}
    const records = data.records || []
    posts.value = target === 1 ? records : posts.value.concat(records)
    page.value = target
    hasMore.value = !!data.hasMore
  } catch (e) {
    if (target === 1) posts.value = []
  } finally {
    loading.value = false
    loadingMore.value = false
  }
}

function goCreate() {
  router.push({ path: '/forum/new', query: movieId.value ? { movieId: movieId.value } : {} })
}

function clearFilter() {
  movieId.value = null
  filterMovie.value = null
  router.replace('/forum')
  fetchPosts(1)
}
</script>

<style scoped>
.forum-page {
  max-width: 960px;
  margin: 0 auto;
  padding: 28px 24px 60px;
  color: var(--color-text);
}
.forum-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 22px;
}
.head-left {
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.forum-head h1 {
  margin: 0;
  font-size: 1.5rem;
}
.head-actions {
  display: flex;
  align-items: center;
  gap: 14px;
}
.fav-link {
  color: var(--color-text-muted);
  font-size: 0.8rem;
  text-decoration: none;
}
.fav-link:hover {
  color: var(--color-accent-gold);
}
.filter-chip {
  border: 1px solid rgba(255, 183, 77, 0.35);
  background: rgba(255, 183, 77, 0.1);
  color: var(--color-accent-gold);
  border-radius: 999px;
  padding: 4px 12px;
  font-size: 0.76rem;
  cursor: pointer;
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
.forum-empty {
  text-align: center;
  padding: 80px 0;
  color: var(--color-text-muted);
}
.forum-empty p {
  margin: 0 0 16px;
}
.forum-skeleton {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.sk-card {
  border: 1px solid var(--color-border);
  border-radius: 14px;
  padding: 18px 20px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.sk-line {
  height: 12px;
  border-radius: 6px;
  background: rgba(255, 255, 255, 0.06);
}
.sk-line.short {
  width: 120px;
}
.sk-line.mid {
  width: 60%;
}
@media (max-width: 640px) {
  .forum-page {
    padding: 20px 14px 40px;
  }
}
</style>
