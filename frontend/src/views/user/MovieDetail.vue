<template>
  <div class="movie-detail">
    <n-spin :show="loading" size="large">
      <!-- 错误状态 -->
      <div v-if="error" class="empty-state error-state">
        <div class="icon">⚠️</div>
        <h3>加载失败</h3>
        <p>{{ error }}</p>
        <n-button type="error" @click="retry">重新加载</n-button>
      </div>

      <!-- 电影不存在 -->
      <div v-else-if="!movie && !loading" class="empty-state">
        <div class="icon">😕</div>
        <h3>电影不存在</h3>
      </div>

      <!-- 正常内容 -->
      <template v-else-if="movie">
        <!-- 头部信息 -->
        <div class="detail-hero">
          <div class="detail-poster">
            <img :src="getMoviePoster(movie.title, movie.posterPath)" :alt="movie.title" />
            <div class="poster-actions">
              <button class="fav-btn" :class="{ active: favorited }" @click="toggleFav">
                <span class="fav-icon">{{ favorited ? '❤️' : '🤍' }}</span>
                <span>{{ favorited ? '已收藏' : '收藏' }}</span>
              </button>
              <button class="fav-btn watch-btn" :class="{ active: watchRecord }" @click="openWatchModal">
                <span class="fav-icon">{{ watchRecord ? '✅' : '🎬' }}</span>
                <span>{{ watchRecord ? (watchRecord.rating ? `已看 ${watchRecord.rating}星` : '已看过') : '标记已看' }}</span>
              </button>
              <button class="fav-btn" @click="$router.push(`/forum?movieId=${movie.id}`)">
                <span class="fav-icon">💬</span>
                <span>影迷圈</span>
              </button>
            </div>
          </div>
          <div class="detail-info">
            <h1>{{ movie.title }}</h1>
            <div class="tags">
              <n-tag v-if="movie.genre" type="error">{{ movie.genre }}</n-tag>
              <n-tag v-if="movie.duration">{{ movie.duration }}分钟</n-tag>
              <n-tag v-if="movie.releaseDate" type="info">{{ formatDate(movie.releaseDate) }}</n-tag>
              <n-tag v-if="movie.runStatus" :type="runTagType" size="small" :bordered="false">
                {{ runStatusText }}
              </n-tag>
            </div>
            <div class="meta-item"><strong>导演：</strong>{{ movie.director || '暂无信息' }}</div>
            <div v-if="movie.cast" class="meta-item"><strong>主演：</strong>{{ movie.cast }}</div>
            <div class="price-tag">¥{{ movie.price }}</div>
            <p v-if="movie.description" class="desc">{{ movie.description }}</p>
          </div>
        </div>

        <!-- 放映场次 -->
        <div class="screenings-section">
          <h3 class="section-title">📅 放映场次</h3>

          <div v-if="screenings.length" class="screening-date-bar">
            <div class="screening-days">
              <button
                v-for="d in screeningDays"
                :key="d.key"
                class="day-chip"
                :class="{ active: d.key === selectedDay }"
                @click="selectedDayTs = d.ts"
              >
                <span class="day-label">{{ d.label }}</span>
                <span class="day-count">{{ d.count }}场</span>
              </button>
            </div>
            <div class="day-picker-wrap">
              <n-date-picker v-model:value="selectedDayTs" type="date" size="small"
                             :is-date-disabled="isDateDisabled" style="width: 140px;" />
              <span class="day-total">共 {{ screeningDayList.length }} 天可售</span>
            </div>
          </div>

          <div v-if="screenings.length && visibleScreenings.length" class="screening-list">
            <div v-for="s in visibleScreenings" :key="s.id" class="screening-item">
              <div class="sc-left">
                <div class="sc-date-row">
                  <span class="sc-date">{{ formatScreeningDate(s.showDate || s.startTime) || '日期待定' }}</span>
                  <span class="sc-status-tag" :class="(s.remainingSeats || 0) <= 0 ? 'soldout' : 'on'">
                    {{ (s.remainingSeats || 0) <= 0 ? '售罄' : '放映中' }}
                  </span>
                </div>
                <div class="sc-info-row">
                  <div class="sc-info-item">
                    <span class="sc-label">时间</span>
                    <span class="sc-value time-range">
                      {{ formatShortTime(s.startTime) || '--' }} ~ {{ formatShortTime(s.endTime) || '--' }}
                    </span>
                  </div>
                  <div class="sc-divider"></div>
                  <div class="sc-info-item">
                    <span class="sc-label">影厅</span>
                    <span class="sc-value hall-name">{{ s.hallNumber || '待定' }}</span>
                  </div>
                  <div class="sc-divider"></div>
                  <div class="sc-info-item">
                    <span class="sc-label">票价</span>
                    <span class="sc-value price-val">¥{{ s.price || movie.price || '--' }}</span>
                  </div>
                  <div class="sc-divider"></div>
                  <div class="sc-info-item">
                    <span class="sc-label">余座</span>
                    <span class="sc-value seat-count" :class="{ low: (s.remainingSeats || 0) > 0 && (s.remainingSeats || 0) <= (s.totalSeats || 1) * 0.2 }">
                      {{ s.remainingSeats ?? '--' }}/{{ s.totalSeats ?? '--' }}
                    </span>
                  </div>
                </div>
              </div>
              <n-button type="error" size="large" :disabled="(s.remainingSeats || 0) <= 0" @click="$router.push(`/seat/${s.id}`)">
                {{ (s.remainingSeats || 0) <= 0 ? '已售罄' : '选座购票' }}
              </n-button>
            </div>
          </div>
          <div v-else-if="screenings.length" class="empty-screenings slim">
            <span class="empty-icon">🗓️</span>
            <p>当天没有场次，换个日期看看</p>
          </div>

          <div v-else class="empty-screenings">
            <span class="empty-icon">{{ movie.runStatus === 'OFFLINE' ? '📼' : '🎬' }}</span>
            <p class="empty-title">{{ emptyScreeningsTitle }}</p>
            <p>{{ emptyScreeningsHint }}</p>
            <n-button v-if="movie.runStatus === 'OFFLINE'" text type="error" @click="$router.push('/')">
              看看正在热映的影片 →
            </n-button>
          </div>
        </div>

        <!-- 预告片 -->
        <div v-if="movie.trailerPath" class="trailer-section">
          <h3 class="section-title">🎬 预告片</h3>
          <!-- B站嵌入播放器 -->
          <div v-if="isBilibili" class="video-wrap bilibili-wrap">
            <iframe
              :src="trailerUrl(movie.trailerPath)"
              scrolling="no"
              frameborder="0"
              allowfullscreen="true"
              class="trailer-iframe"
            ></iframe>
          </div>
          <!-- 本地视频播放器 -->
          <div v-else class="video-wrap" @click="togglePlay">
            <video
              ref="videoRef"
              :src="trailerUrl(movie.trailerPath)"
              class="trailer-video"
              controls
              preload="metadata"
            >
              您的浏览器不支持视频播放
            </video>
            <div v-if="!playing" class="play-overlay">
              <span class="big-play">▶</span>
            </div>
          </div>
        </div>

        <!-- 相似推荐 - 重构后的版本 -->
        <div class="similar-section">
          <h3 class="section-title">🎯 相似推荐</h3>
          
          <!-- 加载状态 -->
          <div v-if="similarLoading" class="similar-grid">
            <SimilarMovieCard v-for="i in 4" :key="`skeleton-${i}`" :loading="true" />
          </div>
          
          <!-- 错误状态 -->
          <div v-else-if="similarError" class="similar-error">
            <div class="error-content">
              <span class="error-icon">😟</span>
              <p>加载推荐失败</p>
              <n-button size="small" @click="loadSimilarMovies">重试</n-button>
            </div>
          </div>
          
          <!-- 正常内容 -->
          <div v-else-if="similarMovies.length" class="similar-grid">
            <SimilarMovieCard 
              v-for="m in similarMovies" 
              :key="m.id" 
              :movie="m"
            />
          </div>
          
          <!-- 无推荐内容 -->
          <div v-else class="similar-empty">
            <span class="empty-icon">🎬</span>
            <p>暂无相似推荐</p>
          </div>
        </div>

        <!-- AI 口碑 -->
        <div class="ai-summary-section">
          <div class="ai-head">
            <h3 class="section-title">✨ AI 口碑
              <span class="ai-badge">AI 生成</span>
            </h3>
            <div class="ai-head-right">
              <n-tag v-if="aiSummary?.cached" size="small" :bordered="false" type="success">缓存</n-tag>
              <n-button
                v-if="aiSummary?.available"
                text
                size="tiny"
                type="error"
                :disabled="aiLoading"
                @click="loadSummary(true)"
              >重新生成</n-button>
            </div>
          </div>

          <div v-if="aiLoading" class="ai-loading">
            <n-spin size="small" />
            <span>正在阅读评论并归纳…</span>
          </div>

          <template v-else-if="aiSummary?.available">
            <p class="ai-verdict">{{ aiSummary.verdict }}</p>

            <div class="ai-cols">
              <div class="ai-col">
                <h5 class="ok">观众认可</h5>
                <ul>
                  <li v-for="(p, i) in aiSummary.pros" :key="'p' + i">{{ p }}</li>
                </ul>
              </div>
              <div class="ai-col">
                <h5 class="bad">主要槽点</h5>
                <ul>
                  <li v-for="(c, i) in aiSummary.cons" :key="'c' + i">{{ c }}</li>
                </ul>
              </div>
            </div>

            <div class="ai-foot">
              <span class="ai-audience">适合：{{ aiSummary.audience }}</span>
              <span class="ai-meta">
                好评 {{ aiSummary.sentiment.positive }}% ·
                {{ aiSummary.reviewCount }} 条评论 ·
                由 {{ aiSummary.model }} 生成
              </span>
            </div>

            <!-- 同一批评论用本地词典算法再算一遍，给出可核实、不依赖模型的比例 -->
            <p class="ai-disclaimer">内容由 AI 生成，仅供参考；以真实评论与影院信息为准。</p>
            <div v-if="aiSummary.localSentiment" class="ai-local">
              评论正文测算（情感词典算法）：正面 {{ aiSummary.localSentiment.positive }}% ·
              负面 {{ aiSummary.localSentiment.negative }}% ·
              覆盖 {{ aiSummary.localSentiment.coverage }}% 的评论
            </div>
          </template>

          <div v-else class="ai-empty">
            {{ aiSummary?.message || '暂无 AI 口碑' }}
          </div>
        </div>

        <!-- 评分与评论 -->
        <div class="reviews-section">
          <h3 class="section-title">💬 评分与评论</h3>

          <!-- 评分统计条 -->
          <div class="review-stats-bar">
            <div class="stats-info">
              <span class="stats-avg">{{ reviewStats.avgRating ? reviewStats.avgRating.toFixed(1) : '0.0' }}</span>
              <n-rate :value="Math.round(reviewStats.avgRating || 0)" readonly :size="18" />
              <span class="stats-count">{{ reviewStats.reviewCount || 0 }} 条评论</span>
            </div>
            <n-button type="error" @click="showReviewModal = true">✏️ 写评论</n-button>
          </div>

          <!-- 评论列表 -->
          <div v-if="reviews.length" class="review-list">
            <div v-for="r in reviews" :key="r.id" class="review-item">
              <div class="review-header">
                <div class="review-user-info">
                  <span class="review-user">{{ r.userName }}</span>
                  <n-rate :value="r.rating" readonly :size="14" />
                </div>
                <div class="review-actions">
                  <span class="review-time">{{ formatTimeFromTs(r.createTime) }}</span>
                  <n-button
                    v-if="auth.user && auth.user.id === r.userId"
                    text
                    size="tiny"
                    type="error"
                    @click="deleteReview(r.id)"
                  >删除</n-button>
                </div>
              </div>
              <p class="review-text">{{ r.content }}</p>

              <div class="review-interact">
                <button class="rv-act" :class="{ on: r.liked }" @click="toggleLike(r)">
                  👍 {{ r.likeCount || 0 }}
                </button>
                <button class="rv-act" @click="openReply(r)">
                  回复{{ r.replies && r.replies.length ? ' ' + r.replies.length : '' }}
                </button>
              </div>

              <div v-if="r.replies && r.replies.length" class="rv-replies">
                <div v-for="rp in r.replies" :key="rp.id" class="rv-reply">
                  <b>{{ rp.userName }}</b>
                  <span>{{ rp.content }}</span>
                </div>
              </div>

              <div v-if="replyTo === r.id" class="rv-reply-box">
                <n-input
                  v-model:value="replyText"
                  size="small"
                  placeholder="说点什么…（回车发送）"
                  @keyup.enter="submitReply(r)"
                />
                <n-button size="small" type="primary" :loading="replyLoading" @click="submitReply(r)">发送</n-button>
              </div>
            </div>
            <div v-if="reviewTotal > reviewPageSize" class="review-pagination">
              <n-pagination
                :page="reviewPage"
                :page-size="reviewPageSize"
                :item-count="reviewTotal"
                @update:page="onReviewPageChange"
              />
            </div>
          </div>
          <div v-else class="review-empty">暂无评论，来写第一条评论吧</div>
        </div>

        <!-- 写评论弹窗 -->
        <n-modal v-model:show="showReviewModal" preset="card" title="写评论" style="max-width: 500px;">
          <div class="review-modal-body">
            <div class="modal-rate-row">
              <span class="modal-label">评分</span>
              <n-rate v-model:value="newRating" :size="24" />
            </div>
            <n-input
              v-model:value="newContent"
              type="textarea"
              :rows="4"
              placeholder="写下你的观影感受..."
              maxlength="500"
              show-count
            />
          </div>
          <template #footer>
            <n-button @click="showReviewModal = false">取消</n-button>
            <n-button type="error" :loading="reviewSubmitting" @click="submitReview">提交</n-button>
          </template>
        </n-modal>

        <!-- 标记已看：写入观影记录，作为推荐算法输入 -->
        <n-modal v-model:show="showWatchModal" preset="card" title="标记已看" style="max-width: 420px;">
          <div class="watch-modal-body">
            <p class="watch-movie-title">{{ movie?.title }}</p>
            <div class="modal-rate-row">
              <span class="modal-label">评分</span>
              <n-rate v-model:value="watchRating" :size="26" />
            </div>
            <n-checkbox v-model:checked="watchFav">同时加入收藏</n-checkbox>
          </div>
          <template #footer>
            <n-space justify="end">
              <n-button @click="showWatchModal = false">取消</n-button>
              <n-button type="error" :loading="watchSubmitting" @click="submitWatch">保存记录</n-button>
            </n-space>
          </template>
        </n-modal>
      </template>
    </n-spin>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import api from '@/utils/api'
import { useSimilarMovies } from '@/composables/useSimilarMovies'
import { useAuthStore } from '@/stores/auth'
import { createDiscreteApi } from 'naive-ui'
import SimilarMovieCard from '@/components/movie/SimilarMovieCard.vue'
import { getMoviePoster, trailerUrl } from '@/utils/poster'

const { message } = createDiscreteApi(['message'])

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const replyTo = ref(null)
const replyText = ref('')
const replyLoading = ref(false)

async function toggleLike(review) {
  if (!auth.isLoggedIn) {
    message.warning('登录后才能点赞')
    return
  }
  try {
    const res = await api.post(`/reviews/${review.id}/like`)
    review.liked = res.data.liked
    review.likeCount = res.data.likeCount
  } catch { /* handled */ }
}

function openReply(review) {
  replyTo.value = replyTo.value === review.id ? null : review.id
  replyText.value = ''
}

async function submitReply(review) {
  if (!replyText.value.trim()) {
    return
  }
  replyLoading.value = true
  try {
    const res = await api.post(`/reviews/${review.id}/reply`, { content: replyText.value })
    if (!review.replies) review.replies = []
    review.replies.push(res.data)
    replyText.value = ''
    replyTo.value = null
  } catch { /* handled */ } finally {
    replyLoading.value = false
  }
}

// 核心状态
const movie = ref(null)
const screenings = ref([])
const selectedDayTs = ref(null)

function dayKeyOf(value) {
  const d = value instanceof Date ? value : new Date(value)
  if (Number.isNaN(d.getTime())) return ''
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

function screeningDate(s) {
  return new Date(String(s.startTime || s.showDate || '').replace(' ', 'T'))
}

const screeningDayList = computed(() => {
  const map = new Map()
  for (const s of screenings.value) {
    const d = screeningDate(s)
    if (Number.isNaN(d.getTime())) continue
    const key = dayKeyOf(d)
    if (!map.has(key)) {
      map.set(key, { key, ts: d.getTime(), date: d, count: 0 })
    }
    map.get(key).count += 1
  }
  return [...map.values()].sort((a, b) => a.ts - b.ts)
})

const screeningDays = computed(() =>
  screeningDayList.value.slice(0, 14).map((d) => ({ ...d, label: formatScreeningDate(d.date) }))
)
const selectedDay = computed(() => (selectedDayTs.value ? dayKeyOf(selectedDayTs.value) : ''))
const visibleScreenings = computed(() =>
  screenings.value.filter((s) => dayKeyOf(screeningDate(s)) === selectedDay.value)
)
const minScreeningTs = computed(() => screeningDayList.value[0]?.ts ?? null)
const maxScreeningTs = computed(() => screeningDayList.value.at(-1)?.ts ?? null)

function isDateDisabled(ts) {
  return (minScreeningTs.value && ts < minScreeningTs.value) || (maxScreeningTs.value && ts > maxScreeningTs.value)
}

const runStatusText = computed(() => {
  switch (movie.value?.runStatus) {
    case 'SHOWING': return '🎬 正在热映'
    case 'ENDING': return '⏳ 即将下映'
    case 'UPCOMING': return '🗓️ 即将上映'
    case 'OFFLINE': return '📼 已下映'
    default: return ''
  }
})
const runTagType = computed(() => {
  switch (movie.value?.runStatus) {
    case 'SHOWING': return 'error'
    case 'ENDING': return 'warning'
    case 'UPCOMING': return 'info'
    default: return 'default'
  }
})
const emptyScreeningsTitle = computed(() => {
  switch (movie.value?.runStatus) {
    case 'OFFLINE': return '该片已在本影院下映'
    case 'UPCOMING': return '影片尚未开画'
    default: return '该片暂无排期'
  }
})
const emptyScreeningsHint = computed(() => {
  if (movie.value?.runStatus === 'OFFLINE') {
    return '不再提供购票，但影评与评分仍然保留，可作为片库资料查看'
  }
  if (movie.value?.runStatus === 'UPCOMING' && movie.value?.runStart) {
    return `预计 ${movie.value.runStart} 开画，开画后即可购票`
  }
  return '请稍后再来，或看看其他正在热映的影片'
})
const loading = ref(true)
const error = ref('')
const videoRef = ref(null)
const playing = ref(false)
const favorited = ref(false)

// 评论相关
const reviewStats = ref({ avgRating: 0, reviewCount: 0 })
const reviews = ref([])
const reviewPage = ref(1)
const reviewTotal = ref(0)
const reviewPageSize = 10
const showReviewModal = ref(false)
const newRating = ref(0)
const newContent = ref('')
const reviewSubmitting = ref(false)

// 计算属性
const movieId = computed(() => Number(route.params.id))
const isBilibili = computed(() => movie.value?.trailerPath?.startsWith('BV'))

// 引入功能模块
const {
  similarMovies, 
  loading: similarLoading, 
  error: similarError, 
  fetchSimilarMovies 
} = useSimilarMovies()

// 监听路由变化，重新加载数据
watch(() => route.params.id, (newId) => {
  if (newId) {
    loadData()
    reviewPage.value = 1
  }
})

// 检查收藏状态
async function checkFavorite() {
  try {
    const res = await api.get(`/favorites/${movieId.value}/check`)
    favorited.value = res.data
  } catch (error) {
    console.error('检查收藏状态失败:', error)
  }
}

// 切换收藏
async function toggleFav() {
  try {
    if (favorited.value) {
      await api.delete(`/favorites/${movieId.value}`)
      favorited.value = false
      message.success('已取消收藏')
    } else {
      await api.post(`/favorites/${movieId.value}`)
      favorited.value = true
      message.success('已收藏')
    }
  } catch (error) {
    console.error('操作收藏失败:', error)
    message.error('操作失败')
  }
}

// ---------- 观影记录 ----------
const watchRecord = ref(null)
const showWatchModal = ref(false)
const watchRating = ref(0)
const watchFav = ref(false)
const watchSubmitting = ref(false)

async function checkWatch() {
  try {
    const res = await api.get(`/watch-history/check/${movieId.value}`)
    watchRecord.value = res.data || null
  } catch (error) {
    console.error('检查观影记录失败:', error)
  }
}

function openWatchModal() {
  if (!auth.user) {
    message.warning('请先登录')
    router.push('/login')
    return
  }
  watchRating.value = watchRecord.value?.rating || 0
  watchFav.value = watchRecord.value?.favorite === 1
  showWatchModal.value = true
}

async function submitWatch() {
  watchSubmitting.value = true
  try {
    await api.post('/watch-history', {
      movieId: movieId.value,
      rating: watchRating.value || null,
      favorite: watchFav.value ? 1 : 0,
    })
    message.success('已记入观影记录')
    showWatchModal.value = false
    await checkWatch()
  } catch (error) {
    console.error('保存观影记录失败:', error)
  } finally {
    watchSubmitting.value = false
  }
}

function togglePlay() {
  const vid = videoRef.value
  if (!vid) return
  if (vid.paused) { 
    vid.play()
    playing.value = true 
  } else { 
    vid.pause()
    playing.value = false 
  }
}

const aiSummary = ref(null)
const aiLoading = ref(false)

async function loadSummary(refresh = false) {
  if (aiLoading.value) return
  aiLoading.value = true
  try {
    const res = await api.get(`/ai/summary/${route.params.id}${refresh ? '?refresh=true' : ''}`)
    aiSummary.value = res.data
  } catch (e) {
    aiSummary.value = { available: false, message: e?.message || 'AI 口碑暂不可用' }
  } finally {
    aiLoading.value = false
  }
}

async function loadReviewStats() {
  try {
    const res = await api.get(`/reviews/stats/${movieId.value}`)
    reviewStats.value = res.data || { avgRating: 0, reviewCount: 0 }
  } catch { /* ignore */ }
}

async function loadReviews() {
  try {
    const res = await api.get('/reviews', {
      params: { movieId: movieId.value, page: reviewPage.value, size: reviewPageSize }
    })
    const data = res.data || {}
    reviews.value = data.records || []
    reviewTotal.value = data.total || 0
  } catch { /* ignore */ }
}

async function submitReview() {
  if (!newRating.value || !newContent.value.trim()) {
    message.warning('请填写评分和评论内容')
    return
  }
  reviewSubmitting.value = true
  try {
    await api.post('/reviews', {
      movieId: movieId.value,
      rating: newRating.value,
      content: newContent.value.trim()
    })
    message.success('评论发表成功')
    showReviewModal.value = false
    newRating.value = 0
    newContent.value = ''
    reviewPage.value = 1
    await Promise.all([loadReviewStats(), loadReviews()])
  } catch { /* handled */ }
  reviewSubmitting.value = false
}

async function deleteReview(id) {
  try {
    await api.delete(`/reviews/${id}`)
    message.success('评论已删除')
    await Promise.all([loadReviewStats(), loadReviews()])
  } catch { /* handled */ }
}

function onReviewPageChange(page) {
  reviewPage.value = page
  loadReviews()
}

// 日期格式化方法
function formatScreeningDate(d) {
  if (!d) return ''
  const date = new Date(d)
  const today = new Date()
  const tomorrow = new Date(today)
  tomorrow.setDate(tomorrow.getDate() + 1)
  if (date.toDateString() === today.toDateString()) return '今天'
  if (date.toDateString() === tomorrow.toDateString()) return '明天'
  return `${date.getMonth() + 1}月${date.getDate()}日`
}

function formatShortTime(t) {
  if (!t) return ''
  const d = new Date(t)
  return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
}

function formatDate(d) {
  if (!d) return ''
  const date = new Date(d)
  return `${date.getFullYear()}-${String(date.getMonth() + 1).padStart(2, '0')}-${String(date.getDate()).padStart(2, '0')}`
}

function formatTimeFromTs(ts) {
  if (!ts) return ''
  const d = new Date(ts)
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')} ${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
}

// 加载相似电影
async function loadSimilarMovies() {
  if (!movie.value) return
  
  console.log('[MovieDetail] 开始加载相似电影...')
  await fetchSimilarMovies(movieId.value, movie.value, 4)
}

// 主数据加载
async function loadData() {
  const id = route.params.id
  loading.value = true
  error.value = ''

  try {
    const [mRes, sRes] = await Promise.all([
      api.get(`/movies/${id}`),
      api.get('/screenings', { params: { movieId: id } })
    ])
    
    movie.value = mRes.data
    const rawScreenings = sRes.data?.records || sRes.data || []
    // 排片窗口拉长到数月后场次较多：过滤掉已开场场次，并把“今天”的排最前面，
    // 用户在详情页看到的第一条就是最近可买的场次
    const now = Date.now()
    const parseTime = (s) => new Date(String(s.startTime || s.showDate || '').replace(' ', 'T')).getTime()
    screenings.value = (Array.isArray(rawScreenings) ? rawScreenings : [])
      .filter((s) => parseTime(s) > now)
      .sort((a, b) => parseTime(a) - parseTime(b))

    // 默认展示最近一天，避免一次平铺两百多天的场次
    const firstScreening = screenings.value[0]
    selectedDayTs.value = firstScreening ? parseTime(firstScreening) : null

    // 检查收藏状态
    await checkFavorite()
    await checkWatch()
    
    // 电影详情加载成功后，再加载相似推荐和评论
    if (movie.value) {
      await loadSimilarMovies()
      await Promise.all([loadReviewStats(), loadReviews()])
      loadSummary()
    }
  } catch (err) {
    error.value = err?.response?.data?.message || err?.message || '加载电影详情失败，请稍后重试'
    message.error(error.value)
  } finally {
    loading.value = false
  }
}

function retry() {
  error.value = ''
  reviewPage.value = 1
  loadData()
}

onMounted(loadData)
</script>

<style scoped>
.movie-detail { 
  max-width: 1100px; 
  margin: 0 auto; 
  padding: 32px 24px; 
  color: #ffffff; 
}

.detail-hero { 
  display: flex; 
  gap: 40px; 
  margin-bottom: 48px; 
}

.detail-poster { 
  flex-shrink: 0; 
}

.detail-poster img { 
  width: 320px; 
  border-radius: 12px; 
  display: block; 
}

.poster-actions { 
  margin-top: 12px; 
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.watch-btn.active {
  border-color: #18a058;
  color: #7ee2b0;
}

.watch-modal-body {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.watch-movie-title {
  margin: 0;
  font-size: 1.05rem;
  font-weight: 600;
  color: #fff;
}


.fav-btn {
  display: flex; 
  align-items: center; 
  gap: 6px;
  width: 100%; 
  padding: 10px; 
  border-radius: 8px;
  border: 1px solid #555;
  background: #1c1c1c; 
  color: #ffffff;
  cursor: pointer; 
  font-size: 0.9rem; 
  transition: all 0.25s; 
  outline: none;
}

.fav-btn:hover { 
  border-color: #e50914; 
}

.fav-btn.active { 
  border-color: #e50914; 
  background: rgba(230,57,70,0.1); 
}

.fav-icon { 
  font-size: 1.1rem; 
  transition: transform 0.3s; 
}

.fav-btn:hover .fav-icon { 
  transform: scale(1.2); 
}

.detail-info { 
  color: #ffffff; 
}

.detail-info h1 { 
  font-size: 2.2rem; 
  color: #ffb74d; 
  margin-bottom: 16px; 
}

.tags { 
  display: flex; 
  gap: 8px; 
  margin-bottom: 16px; 
  flex-wrap: wrap; 
}

.meta-item { 
  color: #ffffff; 
  margin: 8px 0; 
  font-size: 0.95rem; 
}

.meta-item strong { 
  color: #e0e0e0; 
}

.price-tag { 
  font-weight: 700; 
  font-size: 1.6rem; 
  color: #e50914; 
  margin: 16px 0; 
}

.desc { 
  color: #e0e0e0; 
  line-height: 1.8; 
  margin-top: 16px; 
}

/* ===== 预告片 ===== */
.trailer-section { 
  margin-bottom: 48px; 
}

.video-wrap {
  position: relative; 
  border-radius: 12px; 
  overflow: hidden;
  background: #0a0a0a; 
  cursor: pointer;
}

.trailer-video {
  width: 100%;
  display: block;
  border-radius: 12px;
}

.bilibili-wrap {
  padding-top: 56.25%; /* 16:9 比例 */
  position: relative;
}

.trailer-iframe {
  position: absolute;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  border-radius: 12px;
}

.play-overlay {
  position: absolute; 
  inset: 0;
  display: flex; 
  align-items: center; 
  justify-content: center;
  background: rgba(0,0,0,0.3);
}

.big-play {
  width: 72px; 
  height: 72px; 
  border-radius: 50%;
  background: #e50914;
  display: flex; 
  align-items: center; 
  justify-content: center;
  font-size: 1.4rem; 
  color: #fff;
  box-shadow: 0 8px 30px rgba(0, 0, 0, 0.45);
  transition: transform 0.2s;
}

.play-overlay:hover .big-play { 
  transform: scale(1.1); 
}

/* ===== 场次 ===== */
.screening-date-bar {
  display: flex;
  align-items: center;
  gap: 16px;
  margin-bottom: 18px;
  flex-wrap: wrap;
}

.screening-days {
  display: flex;
  gap: 8px;
  overflow-x: auto;
  padding-bottom: 4px;
  flex: 1;
  min-width: 260px;
}

.screening-days::-webkit-scrollbar {
  height: 4px;
}

.screening-days::-webkit-scrollbar-thumb {
  background: rgba(255, 255, 255, 0.15);
  border-radius: 2px;
}

.day-chip {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 2px;
  min-width: 64px;
  padding: 7px 10px;
  border-radius: 8px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  background: rgba(255, 255, 255, 0.03);
  color: rgba(255, 255, 255, 0.72);
  cursor: pointer;
  transition: all 0.2s;
  flex-shrink: 0;
}

.day-chip:hover {
  border-color: rgba(229, 9, 20, 0.5);
  color: #fff;
}

.day-chip.active {
  background: rgba(229, 9, 20, 0.16);
  border-color: #e50914;
  color: #ff5a63;
}

.day-label {
  font-size: 13px;
  font-weight: 600;
}

.day-count {
  font-size: 11px;
  color: rgba(255, 255, 255, 0.4);
}

.day-chip.active .day-count {
  color: rgba(255, 90, 99, 0.8);
}

.day-picker-wrap {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}

.day-total {
  font-size: 12px;
  color: rgba(255, 255, 255, 0.36);
}

.empty-screenings.slim {
  padding: 28px 0;
}

.screenings-section { 
  margin-bottom: 48px; 
}

.screening-list { 
  display: flex; 
  flex-direction: column; 
  gap: 16px; 
}

.screening-item {
  display: flex; 
  justify-content: space-between; 
  align-items: center;
  background: #1c1c1c; 
  border: 1px solid #444;
  padding: 20px 28px; 
  border-radius: 12px; 
  gap: 20px;
  transition: border-color 0.2s, box-shadow 0.2s;
}

.screening-item:hover { 
  border-color: #e50914; 
  box-shadow: 0 0 20px rgba(229,9,20,0.08); 
}

.sc-left { 
  flex: 1; 
  min-width: 0; 
}

.sc-date-row { 
  display: flex; 
  align-items: center; 
  gap: 8px; 
  margin-bottom: 14px; 
}

.sc-date { 
  color: #ffffff; 
  font-size: 1rem; 
  font-weight: 600; 
}

.sc-status-tag {
  padding: 2px 10px; 
  border-radius: 4px; 
  font-size: 0.72rem; 
  font-weight: 600;
}

.sc-status-tag.on { 
  background: rgba(129,199,132,0.18); 
  color: #81C784; 
}

.sc-status-tag.soldout { 
  background: rgba(239,83,80,0.18); 
  color: #EF5350; 
}

.sc-info-row { 
  display: flex; 
  align-items: center; 
  flex-wrap: wrap; 
}

.sc-info-item { 
  display: flex; 
  align-items: center; 
  gap: 6px; 
}

.sc-label { 
  color: #e0e0e0; 
  font-size: 0.78rem; 
  white-space: nowrap; 
}

.sc-value { 
  color: #ffffff; 
  font-size: 0.92rem; 
  font-weight: 500; 
  white-space: nowrap; 
}

.time-range { 
  color: #90CAF9; 
}

.hall-name { 
  color: #ffb74d; 
}

.price-val { 
  color: #e50914; 
  font-weight: 700; 
}

.seat-count { 
  color: #81C784; 
}

.seat-count.low { 
  color: #FFB74D; 
}

.sc-divider {
  width: 1px; 
  height: 18px; 
  background: #444; 
  flex-shrink: 0;
  margin: 0 16px;
}

.empty-screenings {
  text-align: center; 
  padding: 48px 20px;
  background: #1c1c1c; 
  border: 1px solid #444; 
  border-radius: 12px;
}

.empty-screenings .empty-icon { 
  font-size: 2.5rem; 
  display: block; 
  margin-bottom: 12px; 
}

.empty-screenings .empty-title {
  font-size: 1rem;
  color: #e8e8e8;
  margin-bottom: 4px;
}

.empty-screenings p { 
  color: #e0e0e0; 
  font-size: 0.95rem; 
  margin: 0; 
}

/* ===== 相似推荐 - 重构后样式 ===== */
.similar-section { 
  margin-bottom: 48px; 
  position: relative; 
  z-index: 1; 
}

.section-title { 
  font-size: 1.5rem; 
  color: #ffb74d; 
  margin-bottom: 20px; 
}

.similar-grid { 
  display: grid; 
  grid-template-columns: repeat(4, 1fr); 
  gap: 18px; 
}

.similar-error {
  background: #1c1c1c;
  border: 1px solid #444;
  border-radius: 12px;
  padding: 40px;
  text-align: center;
}

.error-content {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 12px;
}

.error-icon {
  font-size: 3rem;
}

.error-content p {
  color: #e0e0e0;
  margin: 0;
}

.similar-empty {
  background: #1c1c1c;
  border: 1px solid #444;
  border-radius: 12px;
  padding: 40px;
  text-align: center;
}

.similar-empty .empty-icon {
  font-size: 2.5rem;
  display: block;
  margin-bottom: 12px;
}

.similar-empty p {
  color: #e0e0e0;
  margin: 0;
}

/* ===== 评分与评论 ===== */
.reviews-section {
  margin-bottom: 48px;
}

/* 评分统计条 */
.review-stats-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  background: #1c1c1c;
  border: 1px solid #444;
  border-radius: 12px;
  padding: 16px 24px;
  margin-bottom: 24px;
}

.stats-info {
  display: flex;
  align-items: center;
  gap: 12px;
}

.stats-avg {
  font-size: 2rem;
  font-weight: 700;
  color: #ffb74d;
}

.stats-count {
  color: #e0e0e0;
  font-size: 0.85rem;
}

.review-item {
  background: #1c1c1c;
  border: 1px solid #555;
  border-radius: 10px;
  padding: 14px 18px;
  margin-bottom: 12px;
}

.review-header {
  display: flex;
  justify-content: space-between;
  margin-bottom: 8px;
  align-items: center;
}

.review-user-info {
  display: flex;
  align-items: center;
  gap: 10px;
}

.review-user {
  font-weight: 600;
  color: #ffb74d;
  font-size: 0.9rem;
}

.review-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.review-time {
  color: #e0e0e0;
  font-size: 0.75rem;
}

.review-text {
  color: #ffffff;
  line-height: 1.6;
  font-size: 0.92rem;
}

.review-interact {
  display: flex;
  gap: 14px;
  margin-top: 8px;
}

.rv-act {
  border: none;
  background: transparent;
  color: #8b8b8b;
  font-size: 0.78rem;
  cursor: pointer;
  padding: 0;
  transition: color 0.2s;
}

.rv-act:hover {
  color: #ff8a80;
}

.rv-act.on {
  color: #e50914;
  font-weight: 600;
}

.rv-replies {
  margin-top: 8px;
  padding: 8px 10px;
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.04);
  display: flex;
  flex-direction: column;
  gap: 5px;
}

.rv-reply {
  font-size: 0.8rem;
  color: #c9c9c9;
  line-height: 1.5;
}

.rv-reply b {
  color: #ffb74d;
  font-weight: 600;
  margin-right: 6px;
}

.rv-reply-box {
  margin-top: 8px;
  display: flex;
  gap: 8px;
  align-items: center;
}

.review-pagination {
  display: flex;
  justify-content: center;
  margin-top: 16px;
}

.review-empty {
  text-align: center;
  color: #e0e0e0;
  padding: 24px;
  background: #1c1c1c;
  border: 1px solid #444;
  border-radius: 10px;
}

/* 写评论弹窗 */
.review-modal-body {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.modal-rate-row {
  display: flex;
  align-items: center;
  gap: 12px;
}

.modal-label {
  color: #ffffff;
  font-size: 0.95rem;
  font-weight: 500;
}

/* ===== 空/错误状态 ===== */
.empty-state { 
  text-align: center; 
  padding: 80px 20px; 
}

.empty-state .icon { 
  font-size: 4rem; 
  margin-bottom: 16px; 
}

.empty-state h3 { 
  font-size: 1.2rem; 
  color: #ffffff; 
  margin-bottom: 8px; 
}

.error-state p { 
  color: #e0e0e0; 
  margin-bottom: 16px; 
  max-width: 400px; 
  word-break: break-word; 
  margin-left: auto; 
  margin-right: auto; 
}

/* ===== 响应式 ===== */
@media (max-width: 768px) {
  .detail-hero { 
    flex-direction: column; 
  }
  
  .detail-poster img { 
    width: 100%; 
    max-width: 280px; 
  }
  
  .detail-info h1 { 
    font-size: 1.6rem; 
  }
  
  .screening-item { 
    flex-direction: column; 
    gap: 16px; 
    align-items: stretch; 
  }
  
  .sc-info-row { 
    gap: 8px 16px; 
  }
  
  .sc-divider { 
    display: none; 
  }
  
  .similar-grid { 
    grid-template-columns: repeat(2, 1fr); 
  }
}

@media (max-width: 480px) {
  .similar-grid { 
    grid-template-columns: 1fr; 
  }
}
/* ===== AI 口碑 ===== */
.ai-local {
  margin-top: 10px;
  padding-top: 10px;
  border-top: 1px dashed #3a3a3a;
  font-size: 12px;
  color: #8a8a8a;
}

.ai-summary-section {
  margin-bottom: 40px;
  background: #1c1c1c;
  border: 1px solid #444;
  border-radius: 12px;
  padding: 20px 24px;
}

.ai-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.ai-head .section-title {
  margin-bottom: 0;
}

.ai-head-right {
  display: flex;
  align-items: center;
  gap: 10px;
}

.ai-loading {
  display: flex;
  align-items: center;
  gap: 10px;
  color: #aaa;
  font-size: 0.9rem;
  padding: 14px 0;
}

.ai-verdict {
  color: #fff;
  font-size: 1.02rem;
  line-height: 1.75;
  font-weight: 500;
  margin: 14px 0 16px;
}

.ai-cols {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 18px;
}

@media (max-width: 720px) {
  .ai-cols {
    grid-template-columns: 1fr;
  }
}

.ai-col h5 {
  margin: 0 0 8px;
  font-size: 0.85rem;
  font-weight: 600;
}

.ai-col h5.ok {
  color: #81c784;
}

.ai-col h5.bad {
  color: #ff8a80;
}

.ai-col ul {
  margin: 0;
  padding-left: 18px;
}

.ai-col li {
  color: #d0d0d0;
  font-size: 0.88rem;
  line-height: 1.8;
}

.ai-foot {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
  margin-top: 16px;
  padding-top: 14px;
  border-top: 1px dashed #3a3a3a;
}

.ai-audience {
  color: #ffb74d;
  font-size: 0.85rem;
}

.ai-meta {
  color: #888;
  font-size: 0.78rem;
}

.ai-empty {
  color: #888;
  font-size: 0.88rem;
  padding: 10px 0;
}
.ai-badge {
  display: inline-block;
  margin-left: 8px;
  padding: 1px 7px;
  border-radius: 9px;
  background: #2a1416;
  border: 1px solid #4a2024;
  color: #e0666c;
  font-size: 0.66rem;
  font-weight: 500;
  vertical-align: middle;
}

.ai-disclaimer {
  margin: 10px 0 0;
  font-size: 0.72rem;
  color: #7f7f7f;
}
</style>
