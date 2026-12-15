<template>
  <div class="ai-page">
    <div class="page-head">
      <div>
        <h3>🎬 AI 一键上片</h3>
        <p>说清楚片名、上映日期、影厅和场次，AI 会查豆瓣资料、抓海报与预告片，并生成排片草案；确认后才会写入。</p>
      </div>
      <n-button quaternary size="small" @click="reset">清空对话</n-button>
    </div>

    <div class="chat-shell">
      <div ref="logEl" class="chat-log">
        <div v-if="!messages.length" class="empty">
          <div class="empty-icon">🍿</div>
          <h4>把上片需求直接说出来</h4>
          <p>例如：2027 年 2 月 6 日《流浪地球3(上)》上映，IMAX 每天 3 场，票价 45。</p>
          <div class="examples">
            <button v-for="example in examples" :key="example" class="example" @click="useExample(example)">
              {{ example }}
            </button>
          </div>
        </div>

        <div v-for="(msg, index) in messages" :key="index" :class="['msg', msg.role]">
          <div class="bubble">
            <div v-if="msg.steps && msg.steps.length" class="steps">
              <span v-for="(step, i) in msg.steps" :key="i" class="step">
                {{ i + 1 }}. {{ toolLabel(step.tool) }}<template v-if="step.summary"> · {{ step.summary }}</template>
              </span>
            </div>
            <div class="text">{{ msg.content }}</div>
            <div v-if="msg.fallbackManual" class="fallback-actions">
              <n-button size="small" type="primary" @click="router.push('/admin/movies/add')">
                去手动上片
              </n-button>
              <span>AI 恢复后可再回来用对话上片</span>
            </div>

            <div v-if="msg.draft" class="draft">
              <div class="draft-top">
                <img class="poster" :src="posterSrc(msg.draft)" alt="海报" @error="onPosterError($event, msg.draft)" />
                <div class="draft-info">
                  <div class="draft-title">{{ msg.draft.title }}</div>
                  <div class="meta">
                    <span v-if="msg.draft.genre">{{ msg.draft.genre }}</span>
                    <span v-if="msg.draft.duration"> · {{ msg.draft.duration }} 分钟</span>
                    <span v-if="msg.draft.releaseDate"> · {{ msg.draft.releaseDate }} 上映</span>
                  </div>
                  <div class="meta" v-if="msg.draft.director">导演：{{ msg.draft.director }}</div>
                  <div class="meta" v-if="msg.draft.cast">主演：{{ msg.draft.cast }}</div>
                  <p class="intro" v-if="msg.draft.description">{{ msg.draft.description }}</p>
                </div>
              </div>

              <div class="schedule">
                <div class="schedule-head">
                  <b>排片预览</b>
                  <span>
                    {{ msg.draft.runStart }} ~ {{ msg.draft.runEnd }} ·
                    {{ msg.draft.screeningCount }} 场 · 每天 {{ msg.draft.showsPerDay }} 场 · 票价 ¥{{ money(msg.draft.price) }}
                  </span>
                </div>
                <div class="meta">影厅：{{ (msg.draft.halls || []).join('、') }}</div>
                <div class="slot-grid" v-if="msg.draft.sampleSlots && msg.draft.sampleSlots.length">
                  <div v-for="(slot, i) in msg.draft.sampleSlots" :key="i" class="slot">
                    <b>{{ slot.start }}</b>
                    <div>{{ slot.hall }} · {{ slot.seats }} 座</div>
                  </div>
                </div>
                <div class="meta" v-if="msg.draft.screeningCount > (msg.draft.sampleSlots || []).length">
                  仅展示前 {{ (msg.draft.sampleSlots || []).length }} 场，其余在确认后写入。
                </div>
                <div v-if="msg.draft.replacedCount" class="replace-note">
                  <b>影厅已满，将替换 {{ msg.draft.replacedCount }} 场无订单旧片</b>
                  <div v-for="(item, i) in msg.draft.replaceSamples || []" :key="i" class="replace-row">
                    {{ item.start }} · {{ item.hall }} · 《{{ item.movieTitle }}》
                  </div>
                  <div v-if="msg.draft.replacedCount > (msg.draft.replaceSamples || []).length" class="meta">
                    仅展示前 {{ (msg.draft.replaceSamples || []).length }} 条，有订单的场次不会动。
                  </div>
                </div>
              </div>

              <div class="assets">
                <span>海报：{{ msg.draft.posterPath ? '已上传 COS' : '使用兜底图' }}</span>
                <span>
                  预告片：
                  <template v-if="msg.draft.trailerPath">
                    已就绪
                    <a :href="trailerLink(msg.draft.trailerPath)" target="_blank" rel="noopener">预览</a>
                  </template>
                  <template v-else-if="msg.draft.trailerStatus === 'RUNNING'">后台下载中…</template>
                  <template v-else-if="msg.draft.trailerStatus === 'FAILED'">下载失败</template>
                  <template v-else>未找到</template>
                </span>
                <span v-if="msg.draft.doubanUrl">
                  <a :href="msg.draft.doubanUrl" target="_blank" rel="noopener">豆瓣条目</a>
                </span>
              </div>

              <ul v-if="msg.draft.warnings && msg.draft.warnings.length" class="warn-list">
                <li v-for="warning in msg.draft.warnings" :key="warning">{{ warning }}</li>
              </ul>

              <div class="actions">
                <template v-if="!msg.draft.committed">
                  <n-button type="error" :loading="msg.draft._committing" @click="commit(msg.draft)">
                    确认上架
                  </n-button>
                  <span class="hint">确认后写入影片库和场次表，不可在此撤销</span>
                </template>
                <template v-else>
                  <span class="committed-hint">✓ 已上架，新增 {{ msg.draft.committedCount }} 场</span>
                  <n-button size="small" @click="router.push('/admin/movies/list')">影片列表</n-button>
                  <n-button size="small" @click="router.push('/admin/screenings')">场次管理</n-button>
                </template>
              </div>
            </div>
          </div>
        </div>

        <div v-if="loading" class="msg assistant">
          <div class="bubble thinking">
            <span class="dot"></span><span class="dot"></span><span class="dot"></span>
            <em>正在检索豆瓣资料并计算空闲场次…</em>
          </div>
        </div>
      </div>

      <div class="composer">
        <n-input
          v-model:value="input"
          type="textarea"
          :autosize="{ minRows: 1, maxRows: 4 }"
          placeholder="例如：2027 年 7 月 30 日《封神第三部》上映，1号厅和 IMAX 厅每天各 2 场，票价 49"
          :disabled="loading"
          @keydown.enter.exact.prevent="send()"
        />
        <n-button type="error" :loading="loading" :disabled="!input.trim()" @click="send()">
          发送
        </n-button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { nextTick, onBeforeUnmount, ref } from 'vue'
import { useRouter } from 'vue-router'
import { createDiscreteApi } from 'naive-ui'
import api from '@/utils/api'
import { getMovieFallback, posterUrl, trailerUrl } from '@/utils/poster'

const { message } = createDiscreteApi(['message'])
const router = useRouter()

const messages = ref([])
const input = ref('')
const loading = ref(false)
const logEl = ref(null)
const timers = []

const examples = [
  '2027年2月6日《流浪地球3(上)》上映，IMAX 每天 3 场，票价 45',
  '2027年7月30日《封神第三部》上映，1号厅和 IMAX 厅每天各 2 场，票价 49',
  '2027年6月18日《蜘蛛侠：超越宇宙》上映，2号厅每天 2 场，票价 39',
]

const TOOL_LABELS = {
  search_movie_online: '豆瓣检索',
  get_movie_detail: '读取影片资料',
  create_movie_draft: '生成排片草案',
}

function toolLabel(tool) {
  return TOOL_LABELS[tool] || tool
}

function history() {
  return messages.value
    .filter((msg) => msg.role === 'user' || (msg.role === 'assistant' && msg.content))
    .slice(-10)
    .map((msg) => ({ role: msg.role, content: msg.content }))
}

async function send() {
  const text = input.value.trim()
  if (!text || loading.value) return
  messages.value.push({ role: 'user', content: text })
  input.value = ''
  loading.value = true
  scrollToBottom()

  let hasDraft = false
  try {
    const res = await api.post('/admin/movie-ai/chat', {
      message: text,
      history: history().slice(0, -1),
    }, { timeout: 180000 })
    const data = res.data || {}
    const reply = {
      role: 'assistant',
      content: data.answer || '这次没有生成结果，请换个说法再试一次。',
      steps: data.steps || [],
    }
    if (data.fallback) reply.fallbackManual = true
    if (data.draft) {
      reply.draft = { ...data.draft, _committing: false }
      hasDraft = true
    }
    messages.value.push(reply)
    if (reply.draft?.trailerJobId && reply.draft.trailerStatus === 'RUNNING') {
      pollTrailer(reply.draft)
    }
  } catch (e) {
    const text = '请求失败：' + (e?.message || '请稍后重试')
    messages.value.push({
      role: 'assistant',
      content: text,
      fallbackManual: !!(e?.message && /AI|模型|服务暂时|冷却/.test(e.message)),
    })
  } finally {
    loading.value = false
    if (hasDraft) {
      scrollToDraft()
    } else {
      scrollToBottom()
    }
  }
}

async function commit(draft) {
  if (draft._committing || draft.committed) return
  draft._committing = true
  try {
    const res = await api.post('/admin/movie-ai/commit', { token: draft.token }, { timeout: 120000 })
    const data = res.data || {}
    draft.committed = true
    draft.movieId = data.movieId
    draft.committedCount = data.screeningCount
    message.success(`《${data.title}》已上架，新增 ${data.screeningCount} 场`)
  } catch {
    // 全局拦截器已提示具体原因
  } finally {
    draft._committing = false
  }
}

function pollTrailer(draft) {
  const timer = setInterval(async () => {
    try {
      const res = await api.get(`/admin/movie-ai/trailer/${draft.trailerJobId}`, { timeout: 15000 })
      const job = res.data || {}
      // 取响应式数组里的同一个草案，直接改原始对象不会触发视图更新
      const live = messages.value.map((msg) => msg.draft)
        .find((item) => item && item.token === draft.token) || draft
      live.trailerStatus = job.status
      if (job.trailerPath) live.trailerPath = job.trailerPath
      if (job.status !== 'RUNNING') clearInterval(timer)
    } catch {
      const live = messages.value.map((msg) => msg.draft)
        .find((item) => item && item.token === draft.token) || draft
      live.trailerStatus = 'FAILED'
      clearInterval(timer)
    }
  }, 2500)
  timers.push(timer)
}

function posterSrc(draft) {
  return draft.posterPath ? posterUrl(draft.posterPath) : getMovieFallback(draft.title || '电影')
}

function onPosterError(event, draft) {
  event.target.src = getMovieFallback(draft.title || '电影')
}

function trailerLink(path) {
  return trailerUrl(path)
}

function money(value) {
  const number = Number(value)
  return Number.isFinite(number) ? number.toFixed(0) : value
}

function useExample(example) {
  input.value = example
  send()
}

function scrollToBottom() {
  nextTick(() => {
    if (logEl.value) logEl.value.scrollTop = logEl.value.scrollHeight
  })
}

/** 草案生成后先让管理员看到海报和影片信息，而不是直接落到底部按钮 */
function scrollToDraft() {
  nextTick(() => {
    if (!logEl.value) return
    const drafts = logEl.value.querySelectorAll('.draft')
    const last = drafts[drafts.length - 1]
    if (last) {
      const top = last.getBoundingClientRect().top - logEl.value.getBoundingClientRect().top
        + logEl.value.scrollTop - 12
      logEl.value.scrollTo({ top: Math.max(0, top), behavior: 'smooth' })
    } else {
      logEl.value.scrollTop = logEl.value.scrollHeight
    }
  })
}

function reset() {
  timers.forEach((timer) => clearInterval(timer))
  timers.length = 0
  messages.value = []
  input.value = ''
}

onBeforeUnmount(() => {
  timers.forEach((timer) => clearInterval(timer))
})
</script>

<style scoped>
.ai-page {
  padding: 4px;
  display: flex;
  flex-direction: column;
  height: calc(100vh - 96px);
  min-height: 560px;
  /* 全局粒子背景是 fixed + z-index 1，静态内容需要抬到它上面 */
  position: relative;
  z-index: 2;
}

.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 14px;
}

.page-head h3 {
  margin: 0;
  font-size: 1.15rem;
  letter-spacing: 0.5px;
  color: var(--color-text);
}

.page-head p {
  margin: 6px 0 0;
  color: #8b8b8b;
  font-size: 0.78rem;
  line-height: 1.6;
}

.chat-shell {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  background: rgba(255, 255, 255, 0.02);
  border: 1px solid rgba(255, 255, 255, 0.08);
  border-radius: 14px;
  overflow: hidden;
}

.chat-log {
  flex: 1;
  overflow-y: auto;
  padding: 22px 26px 10px;
}

.empty {
  max-width: 720px;
  margin: 48px auto 0;
  text-align: center;
  color: #8f8f8f;
}

.empty-icon {
  font-size: 2rem;
  margin-bottom: 8px;
}

.empty h4 {
  margin: 0 0 8px;
  color: #f2f2f2;
  font-size: 1.05rem;
}

.empty p {
  margin: 0;
  font-size: 0.82rem;
  line-height: 1.7;
}

.examples {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-top: 22px;
}

.example {
  text-align: left;
  padding: 10px 14px;
  border-radius: 10px;
  border: 1px solid #2c2c2c;
  background: #171717;
  color: #bdbdbd;
  font-size: 0.8rem;
  cursor: pointer;
  transition: border-color 0.18s ease, color 0.18s ease;
}

.example:hover {
  border-color: #e50914;
  color: #fff;
}

.msg {
  display: flex;
  margin-bottom: 16px;
}

.msg.user {
  justify-content: flex-end;
}

.bubble {
  max-width: min(900px, 90%);
  padding: 13px 16px;
  border-radius: 14px;
  border: 1px solid #2b2b2b;
  background: #171717;
}

.msg.user .bubble {
  max-width: min(720px, 82%);
  background: linear-gradient(135deg, #741118, #430b0f);
  border-color: #8a2027;
}

.text {
  white-space: pre-wrap;
  line-height: 1.72;
  color: #e8e8e8;
  font-size: 0.9rem;
}

.steps {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 10px;
}

.fallback-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 12px;
  padding-top: 12px;
  border-top: 1px dashed #3a2a2a;
}

.fallback-actions span {
  color: #8a8a8a;
  font-size: 0.72rem;
}

.step {
  padding: 2px 8px;
  border-radius: 999px;
  border: 1px solid #333;
  color: #9c9c9c;
  font-size: 0.7rem;
  line-height: 1.6;
}

.draft {
  margin-top: 14px;
  border: 1px solid #343434;
  border-radius: 12px;
  background: #101010;
  overflow: hidden;
}

.draft-top {
  display: flex;
  gap: 16px;
  padding: 16px;
}

.poster {
  width: 120px;
  height: 170px;
  flex: none;
  object-fit: cover;
  border-radius: 8px;
  background: #222;
}

.draft-info {
  min-width: 0;
}

.draft-title {
  color: #fff;
  font-size: 1.12rem;
  font-weight: 700;
}

.meta {
  margin-top: 5px;
  color: #9a9a9a;
  font-size: 0.76rem;
  line-height: 1.6;
}

.intro {
  margin: 8px 0 0;
  color: #b5b5b5;
  font-size: 0.76rem;
  line-height: 1.65;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.schedule {
  padding: 14px 16px;
  border-top: 1px solid #262626;
}

.schedule-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  color: #e8e8e8;
  font-size: 0.82rem;
}

.schedule-head span {
  color: #a8a8a8;
  font-size: 0.74rem;
}

.slot-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  margin-top: 10px;
}

.slot {
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid #2a2a2a;
  background: #181818;
  color: #c9c9c9;
  font-size: 0.73rem;
  line-height: 1.6;
}

.slot b {
  color: #ffb74d;
  font-weight: 600;
}

.assets {
  display: flex;
  flex-wrap: wrap;
  gap: 16px;
  padding: 0 16px 10px;
  color: #9a9a9a;
  font-size: 0.74rem;
}

.assets a {
  color: #ff8a8a;
  margin-left: 4px;
}

.warn-list {
  margin: 0;
  padding: 0 16px 10px 32px;
  color: #e6a23c;
  font-size: 0.74rem;
  line-height: 1.7;
}

.replace-note {
  margin-top: 12px;
  padding: 10px 12px;
  border-radius: 8px;
  border: 1px dashed #4a3a1a;
  background: rgba(230, 162, 60, 0.06);
  color: #d8b06a;
  font-size: 0.74rem;
  line-height: 1.7;
}

.replace-note b {
  color: #e6a23c;
  font-weight: 600;
}

.replace-row {
  color: #a98e63;
  font-size: 0.72rem;
}

.actions {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 16px 16px;
  border-top: 1px solid #262626;
}

.hint {
  color: #777;
  font-size: 0.72rem;
}

.committed-hint {
  color: #67c23a;
  font-size: 0.8rem;
}

.thinking {
  display: flex;
  align-items: center;
  gap: 6px;
  color: #9a9a9a;
}

.thinking em {
  font-style: normal;
  font-size: 0.78rem;
  margin-left: 6px;
}

.dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #e50914;
  animation: blink 1.2s infinite ease-in-out;
}

.dot:nth-child(2) {
  animation-delay: 0.18s;
}

.dot:nth-child(3) {
  animation-delay: 0.36s;
}

@keyframes blink {
  0%, 80%, 100% { opacity: 0.25; transform: translateY(0); }
  40% { opacity: 1; transform: translateY(-2px); }
}

.composer {
  display: flex;
  align-items: flex-end;
  gap: 10px;
  padding: 12px 16px;
  border-top: 1px solid #262626;
  background: #121212;
}

.composer :deep(.n-input) {
  flex: 1;
}

@media (max-width: 900px) {
  .slot-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .draft-top {
    flex-direction: column;
  }

  .poster {
    width: 96px;
    height: 136px;
  }
}
</style>
