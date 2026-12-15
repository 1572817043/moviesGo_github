<template>
  <div class="profile-page">
    <header class="page-head">
      <button class="back" type="button" @click="$router.push('/forum')">← 影迷圈</button>
    </header>

    <div v-if="loading" class="state">加载中…</div>
    <div v-else-if="error" class="state">{{ error }}</div>

    <template v-else-if="profile">
      <section class="profile-card">
        <span class="avatar" :style="{ background: avatarColor(profile.user.id) }">
          {{ profile.user.initial }}
        </span>
        <div class="profile-main">
          <h1>{{ profile.user.name }}</h1>
          <p class="joined">加入于 {{ profile.user.joinedAt || '—' }}</p>
        </div>
        <div class="stats">
          <div class="stat"><b>{{ profile.stats.posts }}</b><span>帖子</span></div>
          <div class="stat"><b>{{ profile.stats.comments }}</b><span>评论</span></div>
          <div class="stat"><b>{{ profile.stats.likes }}</b><span>获赞</span></div>
        </div>
      </section>

      <h2 class="section-title">TA 的帖子</h2>
      <div v-if="!posts.length && !moreLoading" class="state">还没有发帖</div>
      <div v-else class="post-list">
        <ForumPostCard v-for="post in posts" :key="post.id" :post="post" />
      </div>

      <div ref="sentinel" class="load-sentinel">
        <span v-if="moreLoading">加载中…</span>
      </div>
    </template>
  </div>
</template>

<script setup>
import { nextTick, onMounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import api from '@/utils/api'
import { avatarColor } from '@/utils/forum'
import { useInfiniteScroll } from '@/composables/useInfiniteScroll'
import ForumPostCard from '@/components/forum/ForumPostCard.vue'

const route = useRoute()
const userId = route.params.id

const profile = ref(null)
const posts = ref([])
const page = ref(1)
const hasMore = ref(false)
const loading = ref(true)
const moreLoading = ref(false)
const error = ref('')

const { sentinel } = useInfiniteScroll(
  () => hasMore.value && !loading.value && !moreLoading.value,
  () => fetchPage(page.value + 1),
)

onMounted(() => fetchPage(1))

watch(posts, async () => {
  await nextTick()
  if (!hasMore.value || loading.value || moreLoading.value) return
  const el = sentinel.value
  if (el && el.getBoundingClientRect().top < window.innerHeight) {
    fetchPage(page.value + 1)
  }
})

async function fetchPage(target) {
  if (target === 1) loading.value = true
  else moreLoading.value = true
  try {
    const res = await api.get(`/forum/users/${userId}`, { params: { page: target, size: 10 } })
    const data = res.data || {}
    profile.value = { user: data.user, stats: data.stats }
    const pageData = data.posts || {}
    const records = pageData.records || []
    posts.value = target === 1 ? records : posts.value.concat(records)
    page.value = target
    hasMore.value = !!pageData.hasMore
  } catch (e) {
    if (target === 1) {
      profile.value = null
      error.value = '用户不存在或已注销'
    }
  } finally {
    loading.value = false
    moreLoading.value = false
  }
}
</script>

<style scoped>
.profile-page {
  max-width: 820px;
  margin: 0 auto;
  padding: 26px 24px 60px;
  color: var(--color-text);
}
.page-head {
  margin-bottom: 14px;
}
.back {
  border: none;
  background: transparent;
  color: var(--color-text-muted);
  cursor: pointer;
  font-size: 0.84rem;
  padding: 0;
}
.profile-card {
  display: flex;
  align-items: center;
  gap: 18px;
  padding: 20px 22px;
  border: 1px solid var(--color-border);
  background: var(--color-bg-card);
  border-radius: 16px;
}
.avatar {
  width: 56px;
  height: 56px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  color: #fff;
  font-size: 1.3rem;
  font-weight: 700;
  flex: none;
}
.profile-main {
  flex: 1;
  min-width: 0;
}
.profile-main h1 {
  margin: 0;
  font-size: 1.25rem;
}
.joined {
  margin: 4px 0 0;
  font-size: 0.78rem;
  color: var(--color-text-muted);
}
.stats {
  display: flex;
  gap: 22px;
}
.stat {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
}
.stat b {
  font-size: 1.05rem;
}
.stat span {
  font-size: 0.72rem;
  color: var(--color-text-muted);
}
.section-title {
  margin: 22px 0 12px;
  font-size: 0.95rem;
  color: var(--color-text-muted);
  font-weight: 500;
}
.post-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.state {
  padding: 50px 0;
  text-align: center;
  color: var(--color-text-muted);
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
  .profile-page {
    padding: 20px 14px 40px;
  }
  .profile-card {
    flex-wrap: wrap;
  }
  .stats {
    width: 100%;
    justify-content: space-around;
  }
}
</style>
