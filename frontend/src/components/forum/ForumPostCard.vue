<template>
  <article class="post-card" @click="openPost">
    <div class="author-row">
      <button
        v-if="!post.author.imported"
        class="avatar"
        type="button"
        :style="{ background: avatarColor(post.author.id) }"
        @click.stop="openAuthor"
      >{{ post.author.initial }}</button>
      <span
        v-else
        class="avatar plain"
        :style="{ background: avatarColor(post.author.id) }"
      >{{ post.author.initial }}</span>
      <button
        v-if="!post.author.imported"
        class="author-name"
        type="button"
        @click.stop="openAuthor"
      >{{ post.author.name }}</button>
      <span v-else class="author-name plain">{{ post.author.name }}</span>
      <time class="post-time">{{ forumTime(post.createTime) }}</time>
    </div>

    <h2 class="post-title">{{ post.title }}</h2>
    <p class="post-excerpt">{{ post.excerpt }}</p>

    <div v-if="post.images && post.images.length" class="thumb-row">
      <div v-for="(img, index) in post.images.slice(0, 3)" :key="index" class="thumb">
        <img :src="forumImageUrl(img)" :alt="post.title" />
        <span v-if="index === 2 && post.images.length > 3" class="thumb-more">
          +{{ post.images.length - 3 }}
        </span>
      </div>
    </div>

    <footer class="post-foot">
      <span v-if="post.movie" class="movie-chip">🎬 {{ post.movie.title }}</span>
      <span class="foot-right">
        <button
          type="button"
          class="stat"
          :class="{ active: post.liked }"
          @click.stop="toggleLike"
        >
          <span class="heart">♥</span> {{ post.likeCount }}
        </button>
        <span class="stat">💬 {{ post.commentCount }}</span>
        <span v-if="post.favoriteCount" class="stat">⭐ {{ post.favoriteCount }}</span>
        <button
          v-if="showUnfavorite"
          type="button"
          class="stat unfav"
          @click.stop="$emit('unfavorite', post)"
        >取消收藏</button>
      </span>
    </footer>
  </article>
</template>

<script setup>
import { useRouter } from 'vue-router'
import api from '@/utils/api'
import { useAuthStore } from '@/stores/auth'
import { forumImageUrl } from '@/utils/poster'
import { avatarColor, forumTime } from '@/utils/forum'

const props = defineProps({
  post: { type: Object, required: true },
  showUnfavorite: { type: Boolean, default: false },
})

const auth = useAuthStore()
const router = useRouter()

function openPost() {
  router.push(`/forum/${props.post.id}`)
}

function openAuthor() {
  if (props.post.author.imported) return
  router.push(`/u/${props.post.author.id}`)
}

async function toggleLike() {
  if (!auth.isLoggedIn) {
    router.push('/login')
    return
  }
  try {
    const res = await api.post(`/forum/posts/${props.post.id}/like`)
    props.post.liked = res.data.liked
    props.post.likeCount = res.data.likeCount
  } catch (e) {
    // 拦截器已提示
  }
}
</script>

<style scoped>
.post-card {
  border: 1px solid var(--color-border);
  background: var(--color-bg-card);
  border-radius: 14px;
  padding: 18px 20px;
  cursor: pointer;
  transition: border-color 0.18s, transform 0.18s;
}
.post-card:hover {
  border-color: rgba(229, 9, 20, 0.45);
  transform: translateY(-1px);
}
.author-row {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 0.8rem;
}
.avatar.plain {
  cursor: default;
}
.avatar.plain {
  cursor: default;
}
.avatar {
  width: 26px;
  height: 26px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  color: #fff;
  font-size: 0.72rem;
  font-weight: 700;
  border: none;
  cursor: pointer;
  padding: 0;
}
.author-name {
  border: none;
  background: transparent;
  color: var(--color-text);
  font-weight: 600;
  font-size: 0.8rem;
  padding: 0;
  cursor: pointer;
}
.author-name.plain {
  cursor: default;
}
.author-name:hover:not(.plain) {
  color: var(--color-accent-gold);
}
.post-time {
  color: var(--color-text-muted);
}
.post-title {
  margin: 10px 0 6px;
  font-size: 1.06rem;
  line-height: 1.5;
}
.post-excerpt {
  margin: 0;
  color: var(--color-text-muted);
  font-size: 0.86rem;
  line-height: 1.65;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.thumb-row {
  display: flex;
  gap: 8px;
  margin-top: 12px;
}
.thumb {
  position: relative;
  width: 116px;
  height: 116px;
  border-radius: 10px;
  overflow: hidden;
  border: 1px solid var(--color-border);
  flex: none;
}
.thumb img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}
.thumb-more {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  background: rgba(0, 0, 0, 0.55);
  color: #fff;
  font-size: 0.9rem;
}
.post-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 12px;
  font-size: 0.78rem;
  color: var(--color-text-muted);
}
.movie-chip {
  border: 1px solid var(--color-border);
  border-radius: 6px;
  padding: 3px 8px;
  max-width: 60%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.foot-right {
  display: flex;
  align-items: center;
  gap: 14px;
}
.stat {
  border: none;
  background: transparent;
  color: var(--color-text-muted);
  font-size: 0.78rem;
  cursor: default;
  padding: 0;
}

.stat.unfav {
  color: #ff5a63;
  cursor: pointer;
  margin-left: 4px;
}

.stat.unfav:hover {
  text-decoration: underline;
}
button.stat {
  cursor: pointer;
}
button.stat.active {
  color: #ff5b64;
}
@media (max-width: 640px) {
  .thumb {
    width: 92px;
    height: 92px;
  }
}
</style>
