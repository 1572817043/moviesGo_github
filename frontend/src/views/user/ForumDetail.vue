<template>
  <div class="forum-detail">
    <header class="detail-head">
      <button class="back" type="button" @click="$router.push('/forum')">← 影迷圈</button>
    </header>

    <div v-if="loading" class="loading">加载中…</div>

    <template v-else-if="post">
      <article class="post">
        <div class="post-head">
          <button
            v-if="!post.author.imported"
            class="avatar"
            type="button"
            :style="{ background: avatarColor(post.author.id) }"
            @click="openAuthor(post.author)"
          >{{ post.author.initial }}</button>
          <span
            v-else
            class="avatar plain"
            :style="{ background: avatarColor(post.author.id) }"
          >{{ post.author.initial }}</span>
          <div class="post-author">
            <button
              class="author-link"
              type="button"
              :class="{ plain: post.author.imported }"
              @click="openAuthor(post.author)"
            >{{ post.author.name }}</button>
            <time>{{ forumTime(post.createTime) }}</time>
          </div>
          <button v-if="canDelete(post)" class="text-btn danger" type="button" @click="removePost">删除</button>
        </div>

        <h1 class="post-title">{{ post.title }}</h1>
        <p class="post-content">{{ post.content }}</p>

        <div
          v-if="post.images && post.images.length"
          class="post-images"
          :class="{ single: post.images.length === 1 }"
        >
          <img
            v-for="(img, index) in post.images"
            :key="index"
            :src="forumImageUrl(img)"
            alt=""
            @click="openImage(index)"
          />
        </div>

        <div class="post-foot">
          <router-link v-if="post.movie" class="movie-chip" :to="`/detail/${post.movie.id}`">
            🎬 {{ post.movie.title }}
          </router-link>
          <div class="post-actions">
            <button class="like-btn" :class="{ active: post.liked }" type="button" @click="togglePostLike">
              <span class="heart">♥</span> {{ post.likeCount || '点赞' }}
            </button>
            <button class="like-btn fav" :class="{ active: post.favorited }" type="button" @click="toggleFavorite">
              ★ {{ post.favoriteCount || '收藏' }}
            </button>
          </div>
        </div>
      </article>

      <section class="comments">
        <h3>评论 {{ post.commentCount || 0 }}</h3>

        <div v-if="auth.isLoggedIn" class="composer">
          <textarea
            v-model="rootText"
            rows="2"
            maxlength="500"
            placeholder="说点什么…"
          />
          <div class="composer-bar">
            <span>{{ rootText.length }}/500</span>
            <button type="button" :disabled="sendingRoot || !rootText.trim()" @click="submitRoot">
              {{ sendingRoot ? '发送中…' : '发送' }}
            </button>
          </div>
        </div>
        <button v-else class="login-tip" type="button" @click="$router.push('/login')">登录后参与讨论</button>

        <p v-if="!comments.length" class="no-comment">还没有评论，来抢第一条</p>

        <div v-for="comment in comments" :key="comment.id" class="comment">
          <span class="avatar small" :style="{ background: avatarColor(comment.author.id) }">
            {{ comment.author.initial }}
          </span>
          <div class="comment-main">
            <div class="comment-head">
              <button
                v-if="!comment.author.imported"
                class="author-link"
                type="button"
                @click="openAuthor(comment.author)"
              >{{ comment.author.name }}</button>
              <b v-else>{{ comment.author.name }}</b>
              <time>{{ forumTime(comment.createTime) }}</time>
              <button v-if="canDelete(comment)" class="text-btn danger" type="button" @click="removeComment(comment, null)">
                删除
              </button>
            </div>
            <p class="comment-text">{{ comment.content }}</p>
            <div class="comment-actions">
              <button type="button" :class="{ active: comment.liked }" @click="likeComment(comment)">
                ♥ {{ comment.likeCount || '赞' }}
              </button>
              <button type="button" @click="startReply(comment)">回复</button>
            </div>

            <div v-if="isReplying(comment)" class="reply-box">
              <textarea
                v-model="replyText"
                rows="2"
                maxlength="500"
                :placeholder="`回复 @${comment.author.name}`"
              />
              <div class="reply-bar">
                <button type="button" class="cancel" @click="cancelReply">取消</button>
                <button type="button" :disabled="sendingReply || !replyText.trim()" @click="submitReply">
                  {{ sendingReply ? '发送中…' : '发送' }}
                </button>
              </div>
            </div>

            <div v-if="comment.replies && comment.replies.length" class="replies">
              <div v-for="reply in comment.replies" :key="reply.id" class="reply">
                <span class="avatar tiny" :style="{ background: avatarColor(reply.author.id) }">
                  {{ reply.author.initial }}
                </span>
                <div class="reply-main">
                  <div class="comment-head">
                    <button
                      v-if="!reply.author.imported"
                      class="author-link"
                      type="button"
                      @click="openAuthor(reply.author)"
                    >{{ reply.author.name }}</button>
                    <b v-else>{{ reply.author.name }}</b>
                    <template v-if="reply.replyToName">
                      <span class="reply-to">回复</span>
                      <b class="reply-to-name">@{{ reply.replyToName }}</b>
                    </template>
                    <time>{{ forumTime(reply.createTime) }}</time>
                    <button v-if="canDelete(reply)" class="text-btn danger" type="button" @click="removeComment(reply, comment)">
                      删除
                    </button>
                  </div>
                  <p class="comment-text">{{ reply.content }}</p>
                  <div class="comment-actions">
                    <button type="button" :class="{ active: reply.liked }" @click="likeComment(reply)">
                      ♥ {{ reply.likeCount || '赞' }}
                    </button>
                    <button type="button" @click="startReply(reply)">回复</button>
                  </div>

                  <div v-if="isReplying(reply)" class="reply-box">
                    <textarea
                      v-model="replyText"
                      rows="2"
                      maxlength="500"
                      :placeholder="`回复 @${reply.author.name}`"
                    />
                    <div class="reply-bar">
                      <button type="button" class="cancel" @click="cancelReply">取消</button>
                      <button type="button" :disabled="sendingReply || !replyText.trim()" @click="submitReply">
                        {{ sendingReply ? '发送中…' : '发送' }}
                      </button>
                    </div>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </div>

        <div ref="commentSentinel" class="load-sentinel">
          <span v-if="loadingMore">加载中…</span>
        </div>
      </section>
    </template>
    <teleport to="body">
      <div v-if="previewIndex >= 0" class="image-viewer" @click.self="closePreview">
        <button class="viewer-close" type="button" @click="closePreview">✕</button>
        <button
          v-if="post.images.length > 1"
          class="viewer-nav prev"
          type="button"
          @click.stop="stepPreview(-1)"
        >‹</button>
        <img :src="forumImageUrl(post.images[previewIndex])" alt="" />
        <button
          v-if="post.images.length > 1"
          class="viewer-nav next"
          type="button"
          @click.stop="stepPreview(1)"
        >›</button>
        <span class="viewer-count">{{ previewIndex + 1 }} / {{ post.images.length }}</span>
      </div>
    </teleport>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import api from '@/utils/api'
import { useAuthStore } from '@/stores/auth'
import { forumImageUrl } from '@/utils/poster'
import { avatarColor, forumTime } from '@/utils/forum'
import { useInfiniteScroll } from '@/composables/useInfiniteScroll'

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()

const postId = route.params.id
const post = ref(null)
const comments = ref([])
const loading = ref(true)
const commentPage = ref(1)
const commentHasMore = ref(false)
const loadingMore = ref(false)

const rootText = ref('')
const sendingRoot = ref(false)
const replyTarget = ref(null)
const replyText = ref('')
const sendingReply = ref(false)
const previewIndex = ref(-1)

const { sentinel: commentSentinel } = useInfiniteScroll(
  () => commentHasMore.value && !loadingMore.value && !loading.value,
  () => loadMoreComments(),
)

const currentUserId = computed(() => auth.user?.id)

onMounted(async () => {
  await Promise.all([loadPost(), loadComments(1)])
  window.addEventListener('keydown', onKeydown)
})

watch(comments, async () => {
  await nextTick()
  if (!commentHasMore.value || loading.value || loadingMore.value) return
  const el = commentSentinel.value
  if (el && el.getBoundingClientRect().top < window.innerHeight) {
    loadMoreComments()
  }
})

onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKeydown)
  document.body.style.overflow = ''
})

async function loadPost() {
  try {
    const res = await api.get(`/forum/posts/${postId}`)
    post.value = res.data
  } catch (e) {
    router.replace('/forum')
  } finally {
    loading.value = false
  }
}

async function loadComments(page) {
  try {
    const res = await api.get(`/forum/posts/${postId}/comments`, { params: { page, size: 10 } })
    const data = res.data || {}
    const records = data.records || []
    comments.value = page === 1 ? records : comments.value.concat(records)
    commentPage.value = page
    commentHasMore.value = !!data.hasMore
  } catch (e) {
    if (page === 1) comments.value = []
  }
}

function loadMoreComments() {
  if (loadingMore.value) return
  loadingMore.value = true
  loadComments(commentPage.value + 1).finally(() => {
    loadingMore.value = false
  })
}

function canDelete(item) {
  if (!auth.isLoggedIn || !item) return false
  return item.author.id === currentUserId.value || auth.user?.role === 'admin'
}

async function toggleFavorite() {
  if (!auth.isLoggedIn) {
    router.push('/login')
    return
  }
  try {
    const res = await api.post(`/forum/posts/${postId}/favorite`)
    post.value.favorited = res.data.favorited
    post.value.favoriteCount = res.data.favoriteCount
  } catch (e) {
    // 拦截器已提示
  }
}

function openAuthor(author) {
  if (!author || author.imported) return
  router.push(`/u/${author.id}`)
}

async function togglePostLike() {
  if (!auth.isLoggedIn) {
    router.push('/login')
    return
  }
  try {
    const res = await api.post(`/forum/posts/${postId}/like`)
    post.value.liked = res.data.liked
    post.value.likeCount = res.data.likeCount
  } catch (e) {
    // 拦截器已提示
  }
}

async function likeComment(comment) {
  if (!auth.isLoggedIn) {
    router.push('/login')
    return
  }
  try {
    const res = await api.post(`/forum/comments/${comment.id}/like`)
    comment.liked = res.data.liked
    comment.likeCount = res.data.likeCount
  } catch (e) {
    // 拦截器已提示
  }
}

async function submitRoot() {
  const content = rootText.value.trim()
  if (!content || sendingRoot.value) return
  sendingRoot.value = true
  try {
    const res = await api.post(`/forum/posts/${postId}/comments`, { content })
    comments.value.push({ ...res.data, replies: [] })
    post.value.commentCount = (post.value.commentCount || 0) + 1
    rootText.value = ''
    await nextTick()
  } catch (e) {
    // 拦截器已提示
  } finally {
    sendingRoot.value = false
  }
}

function startReply(comment) {
  if (!auth.isLoggedIn) {
    router.push('/login')
    return
  }
  replyTarget.value = comment
  replyText.value = ''
  nextTick(() => {
    const boxes = document.querySelectorAll('.reply-box textarea')
    if (boxes.length) boxes[boxes.length - 1].focus()
  })
}

function isReplying(comment) {
  return replyTarget.value?.id === comment.id
}

function cancelReply() {
  replyTarget.value = null
  replyText.value = ''
}

async function submitReply() {
  const content = replyText.value.trim()
  const target = replyTarget.value
  if (!content || !target || sendingReply.value) return
  sendingReply.value = true
  try {
    const res = await api.post(`/forum/posts/${postId}/comments`, {
      content,
      parentId: target.id,
    })
    const created = res.data
    const root = comments.value.find((item) => item.id === created.parentId)
    if (root) {
      if (!root.replies) root.replies = []
      root.replies.push(created)
    }
    post.value.commentCount = (post.value.commentCount || 0) + 1
    cancelReply()
  } catch (e) {
    // 拦截器已提示
  } finally {
    sendingReply.value = false
  }
}

async function removeComment(comment, root) {
  if (!window.confirm('删除这条评论？')) return
  try {
    await api.delete(`/forum/comments/${comment.id}`)
    if (root) {
      root.replies = root.replies.filter((item) => item.id !== comment.id)
      post.value.commentCount = Math.max(0, (post.value.commentCount || 0) - 1)
    } else {
      const removed = 1 + (comment.replies?.length || 0)
      comments.value = comments.value.filter((item) => item.id !== comment.id)
      post.value.commentCount = Math.max(0, (post.value.commentCount || 0) - removed)
    }
    if (isReplying(comment)) cancelReply()
  } catch (e) {
    // 拦截器已提示
  }
}

async function removePost() {
  if (!window.confirm('删除这篇帖子？评论会一起删除。')) return
  try {
    await api.delete(`/forum/posts/${postId}`)
    router.replace('/forum')
  } catch (e) {
    // 拦截器已提示
  }
}

function openImage(index) {
  previewIndex.value = index
  document.body.style.overflow = 'hidden'
}

function closePreview() {
  previewIndex.value = -1
  document.body.style.overflow = ''
}

function stepPreview(step) {
  const total = post.value?.images?.length || 0
  if (total < 2) return
  previewIndex.value = (previewIndex.value + step + total) % total
}

function onKeydown(event) {
  if (previewIndex.value < 0) return
  if (event.key === 'Escape') closePreview()
  if (event.key === 'ArrowLeft') stepPreview(-1)
  if (event.key === 'ArrowRight') stepPreview(1)
}
</script>

<style scoped>
.forum-detail {
  max-width: 760px;
  margin: 0 auto;
  padding: 22px 24px 60px;
  color: var(--color-text);
}
.detail-head {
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
.loading {
  padding: 80px 0;
  text-align: center;
  color: var(--color-text-muted);
}
.post {
  border-bottom: 1px solid var(--color-border);
  padding-bottom: 20px;
}
.post-head {
  display: flex;
  align-items: center;
  gap: 10px;
}
.avatar {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  color: #fff;
  font-size: 0.82rem;
  font-weight: 700;
  flex: none;
}
.avatar.small {
  width: 30px;
  height: 30px;
  font-size: 0.74rem;
}
.avatar.tiny {
  width: 24px;
  height: 24px;
  font-size: 0.66rem;
}
.post-author {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 2px;
  flex: 1;
}
.post-author time {
  font-size: 0.72rem;
  color: var(--color-text-muted);
}
.text-btn {
  border: none;
  background: transparent;
  color: var(--color-text-muted);
  font-size: 0.74rem;
  cursor: pointer;
}
.text-btn.danger:hover {
  color: #ff6b73;
}
.post-title {
  margin: 14px 0 8px;
  font-size: 1.32rem;
  line-height: 1.5;
}
.post-content {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-word;
  font-size: 0.94rem;
  line-height: 1.85;
}
.post-images {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(150px, 1fr));
  gap: 8px;
  margin-top: 14px;
}
.post-images img {
  width: 100%;
  aspect-ratio: 1;
  object-fit: cover;
  border-radius: 10px;
  border: 1px solid var(--color-border);
  cursor: zoom-in;
  display: block;
}
.post-images.single {
  display: block;
}
.post-images.single img {
  width: auto;
  max-width: 340px;
  max-height: 460px;
  aspect-ratio: auto;
}
.post-images.single {
  display: block;
}
.post-images.single img {
  width: auto;
  max-width: 340px;
  max-height: 460px;
  aspect-ratio: auto;
}
.post-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}
.author-link {
  border: none;
  background: transparent;
  color: var(--color-text);
  font-weight: 600;
  font-size: 0.8rem;
  padding: 0;
  cursor: pointer;
}
.author-link:hover {
  color: var(--color-accent-gold);
}
.author-link.plain {
  cursor: default;
}
.avatar.plain {
  cursor: default;
}
.post-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 16px;
}
.movie-chip {
  border: 1px solid var(--color-border);
  border-radius: 6px;
  padding: 4px 9px;
  font-size: 0.78rem;
  color: var(--color-text-muted);
  text-decoration: none;
  max-width: 65%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.movie-chip:hover {
  color: var(--color-text);
  border-color: rgba(229, 9, 20, 0.4);
}
.like-btn {
  border: 1px solid var(--color-border);
  background: transparent;
  color: var(--color-text-muted);
  border-radius: 999px;
  padding: 5px 14px;
  font-size: 0.8rem;
  cursor: pointer;
}
.like-btn.active {
  color: #ff5b64;
  border-color: rgba(255, 91, 100, 0.5);
  background: rgba(255, 91, 100, 0.08);
}
.like-btn.fav.active {
  color: var(--color-accent-gold);
  border-color: rgba(255, 183, 77, 0.5);
  background: rgba(255, 183, 77, 0.1);
}
.comments {
  padding-top: 20px;
}
.comments h3 {
  margin: 0 0 14px;
  font-size: 1rem;
}
.composer {
  border: 1px solid var(--color-border);
  border-radius: 12px;
  background: var(--color-bg-card);
  padding: 10px 12px;
}
.composer textarea {
  width: 100%;
  border: none;
  background: transparent;
  color: var(--color-text);
  resize: none;
  outline: none;
  font-family: inherit;
  font-size: 0.9rem;
  line-height: 1.7;
}
.composer-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 0.72rem;
  color: var(--color-text-muted);
}
.composer-bar button {
  border: none;
  border-radius: 8px;
  padding: 5px 16px;
  background: var(--gradient-primary);
  color: #fff;
  font-weight: 600;
  cursor: pointer;
}
.composer-bar button:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}
.login-tip {
  width: 100%;
  border: 1px dashed var(--color-border);
  background: transparent;
  color: var(--color-text-muted);
  border-radius: 10px;
  padding: 12px;
  cursor: pointer;
}
.no-comment {
  margin: 24px 0;
  text-align: center;
  color: var(--color-text-muted);
  font-size: 0.84rem;
}
.comment {
  display: flex;
  gap: 10px;
  padding: 16px 0;
  border-bottom: 1px solid rgba(255, 255, 255, 0.05);
}
.comment-main {
  flex: 1;
  min-width: 0;
}
.comment-head {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 0.8rem;
  flex-wrap: wrap;
}
.comment-head time {
  color: var(--color-text-muted);
  font-size: 0.72rem;
}
.comment-head .text-btn {
  margin-left: auto;
}
.comment-text {
  margin: 5px 0 6px;
  font-size: 0.9rem;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
}
.comment-actions {
  display: flex;
  align-items: center;
  gap: 14px;
}
.comment-actions button {
  border: none;
  background: transparent;
  color: var(--color-text-muted);
  font-size: 0.74rem;
  cursor: pointer;
  padding: 0;
}
.comment-actions button.active {
  color: #ff5b64;
}
.replies {
  margin-top: 10px;
  padding: 10px 12px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.03);
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.reply {
  display: flex;
  gap: 8px;
}
.reply-main {
  flex: 1;
  min-width: 0;
}
.reply-to {
  color: var(--color-text-muted);
  font-size: 0.74rem;
}
.reply-to-name {
  font-size: 0.76rem;
  color: var(--color-accent-gold);
}
.reply-box {
  margin-top: 8px;
  border: 1px solid var(--color-border);
  border-radius: 10px;
  padding: 8px 10px;
  background: var(--color-bg-card);
}
.reply-box textarea {
  width: 100%;
  border: none;
  background: transparent;
  color: var(--color-text);
  resize: none;
  outline: none;
  font-family: inherit;
  font-size: 0.86rem;
  line-height: 1.6;
}
.reply-bar {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
.reply-bar button {
  border: none;
  border-radius: 7px;
  padding: 4px 12px;
  font-size: 0.76rem;
  cursor: pointer;
  background: var(--gradient-primary);
  color: #fff;
}
.reply-bar .cancel {
  background: transparent;
  color: var(--color-text-muted);
}
.reply-bar button:disabled {
  opacity: 0.45;
}
.load-sentinel {
  height: 32px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--color-text-muted);
  font-size: 0.75rem;
}
.image-viewer {
  position: fixed;
  inset: 0;
  z-index: 3000;
  background: rgba(0, 0, 0, 0.94);
  backdrop-filter: blur(6px);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 40px;
}
.image-viewer img {
  max-width: 92vw;
  max-height: 88vh;
  object-fit: contain;
  border-radius: 6px;
  box-shadow: 0 20px 60px rgba(0, 0, 0, 0.6);
}
.viewer-close {
  position: absolute;
  top: 18px;
  right: 22px;
  width: 36px;
  height: 36px;
  border-radius: 50%;
  border: none;
  background: rgba(255, 255, 255, 0.12);
  color: #fff;
  font-size: 1rem;
  cursor: pointer;
}
.viewer-nav {
  position: absolute;
  top: 50%;
  transform: translateY(-50%);
  width: 44px;
  height: 64px;
  border: none;
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.1);
  color: #fff;
  font-size: 2rem;
  line-height: 1;
  cursor: pointer;
}
.viewer-nav.prev {
  left: 18px;
}
.viewer-nav.next {
  right: 18px;
}
.viewer-nav:hover,
.viewer-close:hover {
  background: rgba(255, 255, 255, 0.22);
}
.viewer-count {
  position: absolute;
  bottom: 20px;
  left: 50%;
  transform: translateX(-50%);
  color: rgba(255, 255, 255, 0.75);
  font-size: 0.8rem;
}
@media (max-width: 640px) {
  .forum-detail {
    padding: 18px 14px 40px;
  }
  .post-images {
    grid-template-columns: repeat(3, 1fr);
  }
}
</style>
