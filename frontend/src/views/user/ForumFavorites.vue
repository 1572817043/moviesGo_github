<template>
  <div class="fav-page">
    <header class="page-head">
      <button class="back" type="button" @click="$router.push('/forum')">← 影迷圈</button>
      <h1>我的收藏</h1>
    </header>

    <div v-if="loading" class="state">加载中…</div>

    <div v-else-if="!posts.length" class="state empty">
      <p>还没有收藏的帖子</p>
      <n-button type="error" @click="$router.push('/forum')">去影迷圈看看</n-button>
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
import api from '@/utils/api'
import { useInfiniteScroll } from '@/composables/useInfiniteScroll'
import ForumPostCard from '@/components/forum/ForumPostCard.vue'

const posts = ref([])
const page = ref(1)
const hasMore = ref(false)
const loading = ref(true)
const loadingMore = ref(false)

const { sentinel } = useInfiniteScroll(
  () => hasMore.value && !loading.value && !loadingMore.value,
  () => fetchPage(page.value + 1),
)

onMounted(() => fetchPage(1))

watch(posts, async () => {
  await nextTick()
  if (!hasMore.value || loading.value || loadingMore.value) return
  const el = sentinel.value
  if (el && el.getBoundingClientRect().top < window.innerHeight) {
    fetchPage(page.value + 1)
  }
})

async function fetchPage(target) {
  if (target === 1) loading.value = true
  else loadingMore.value = true
  try {
    const res = await api.get('/forum/favorites', { params: { page: target, size: 10 } })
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
</script>

<style scoped>
.fav-page {
  max-width: 960px;
  margin: 0 auto;
  padding: 28px 24px 60px;
  color: var(--color-text);
}
.page-head {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 20px;
}
.page-head h1 {
  margin: 0;
  font-size: 1.4rem;
}
.back {
  border: none;
  background: transparent;
  color: var(--color-text-muted);
  cursor: pointer;
  font-size: 0.84rem;
  padding: 0;
}
.post-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.state {
  padding: 60px 0;
  text-align: center;
  color: var(--color-text-muted);
}
.state.empty p {
  margin: 0 0 16px;
}
.load-sentinel {
  height: 28px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--color-text-muted);
  font-size: 0.75rem;
}
@media (max-width: 640px) {
  .fav-page {
    padding: 20px 14px 40px;
  }
}
</style>
