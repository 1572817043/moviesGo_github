<template>
  <div class="ai-chat-page">
    <aside class="conv-side">
      <button class="new-btn" type="button" @click="createConversation">＋ 新建对话</button>
      <input v-model="keyword" class="conv-search" placeholder="搜索会话或消息…" @input="onSearch" />
      <div class="conv-list">
        <div
          v-for="conv in conversations"
          :key="conv.sessionId"
          class="conv-item"
          :class="{ active: conv.sessionId === activeId }"
          @click="selectConversation(conv.sessionId)"
        >
          <div class="conv-title" title="双击重命名" @dblclick.stop="renameConversation(conv)">{{ conv.title || '新对话' }}</div>
          <div class="conv-meta">{{ shortTime(conv.updated_at) }} · {{ conv.msg_count || 0 }} 条</div>
          <button class="conv-del" type="button" title="删除会话" @click.stop="removeConversation(conv.sessionId)">🗑</button>
        </div>
        <p v-if="!conversations.length" class="conv-empty">还没有历史对话</p>
      </div>
    </aside>

    <main class="chat-main">
      <header class="chat-head">
        <div>
          <h2>AI 助手</h2>
        </div>
      </header>

      <div ref="bodyRef" class="chat-body">
        <div v-if="hasMore" class="load-more">
          <button type="button" @click="loadEarlier">加载更早的消息</button>
        </div>
        <div v-if="!messages.length" class="chat-empty">
          <div class="empty-icon">🎬</div>
          <h3>问点什么？</h3>
          <div class="suggests">
            <button v-for="q in suggestions" :key="q" type="button" @click="send(q)">{{ q }}</button>
          </div>
        </div>

        <div v-for="(m, idx) in messages" :key="idx" class="msg" :class="m.role">
          <AiMessageBody
            :message="m"
            @pick-movie="pickMovie"
            @pick-option="pickShow"
            @buy="openBuy"
            @pay="goOrders"
            @suggest="send"
            @open-movie="goMovie"
            @loaded="scrollToDraftCard"
          />
        </div>
      </div>

      <footer class="chat-input">
        <textarea
          v-model="input"
          rows="2"
          placeholder="例如：今天《沙丘3》还有好座位吗？"
          @keydown.enter.exact.prevent="send()"
        ></textarea>
        <button type="button" :disabled="loading || !input.trim()" @click="send()">
          {{ loading ? '回答中…' : '发送' }}
        </button>
      </footer>
    </main>

    <AiBuyModal
      v-model:show="showBuy"
      :draft="buyDraft"
      @go-seat="goSeat"
      @go-orders="goOrders"
      @need-login="goLogin"
    />
  </div>
</template>

<script setup>
import { nextTick, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import api from '@/utils/api'
import AiMessageBody from '@/components/ai/AiMessageBody.vue'
import AiBuyModal from '@/components/ai/AiBuyModal.vue'

const router = useRouter()
const conversations = ref([])
const activeId = ref('')
const messages = ref([])
const input = ref('')
const loading = ref(false)
const showBuy = ref(false)
const buyDraft = ref(null)
const bodyRef = ref(null)
const keyword = ref('')
const hasMore = ref(false)
const firstId = ref(null)
let searchTimer = null

const suggestions = [
  '今天有什么热门片？',
  '《沙丘3》明天有什么场次？',
  '退票要手续费吗？',
]

onMounted(async () => {
  await loadConversations()
  if (conversations.value.length) {
    await selectConversation(conversations.value[0].sessionId)
  }
})

async function loadConversations() {
  try {
    const res = await api.get('/ai/conversations', {
      params: keyword.value.trim() ? { keyword: keyword.value.trim() } : {},
    })
    conversations.value = res.data || []
    if (activeId.value && !conversations.value.some((c) => c.sessionId === activeId.value)) {
      activeId.value = ''
      messages.value = []
    }
  } catch (e) {
    conversations.value = []
  }
}

function onSearch() {
  clearTimeout(searchTimer)
  searchTimer = setTimeout(loadConversations, 300)
}

async function renameConversation(conv) {
  const next = window.prompt('会话名称（1–40 字）', conv.title || '新对话')
  if (next === null) return
  const title = next.trim()
  if (!title || title.length > 40) {
    window.alert('标题需在 1–40 个字符之间')
    return
  }
  try {
    await api.patch(`/ai/conversations/${conv.sessionId}`, { title })
    conv.title = title
  } catch (e) {
    // 拦截器已提示
  }
}

let creating = false
async function createConversation() {
  // 已经有一个没说话的新对话就直接切过去，避免狂点生成一堆空会话
  const blank = conversations.value.find((c) => c.title === '新对话' && !c.msg_count)
  if (blank) {
    await selectConversation(blank.sessionId)
    return
  }
  if (creating) return
  creating = true
  try {
    const res = await api.post('/ai/conversations')
    const sid = res.data?.sessionId
    if (!sid) return
    conversations.value.unshift({ sessionId: sid, title: '新对话', msg_count: 0, updated_at: '' })
    activeId.value = sid
    messages.value = []
    hasMore.value = false
    firstId.value = null
  } catch (e) {
    // 未登录等错误已由拦截器提示
  } finally {
    creating = false
  }
}

async function selectConversation(sid) {
  if (!sid) return
  // 切走时把没说过话的草稿会话从侧栏移除（后端同样不会保留）
  const current = conversations.value.find((c) => c.sessionId === activeId.value)
  if (current && current.sessionId !== sid && current.title === '新对话' && !current.msg_count) {
    conversations.value = conversations.value.filter((c) => c.sessionId !== current.sessionId)
  }
  activeId.value = sid
  messages.value = []
  try {
    const res = await api.get(`/ai/conversations/${sid}/messages`, { params: { limit: 30 } })
    const rows = res.data || []
    messages.value = toMessages(rows)
    hasMore.value = rows.length >= 30
    firstId.value = rows.length ? rows[0].id : null
    await scrollBottom()
  } catch (e) {
    messages.value = []
    hasMore.value = false
    firstId.value = null
  }
}

async function loadEarlier() {
  if (!activeId.value || !firstId.value) return
  const el = bodyRef.value
  const keepHeight = el ? el.scrollHeight : 0
  try {
    const res = await api.get(`/ai/conversations/${activeId.value}/messages`, {
      params: { limit: 30, beforeId: firstId.value },
    })
    const rows = res.data || []
    if (!rows.length) {
      hasMore.value = false
      return
    }
    messages.value = toMessages(rows).concat(messages.value)
    hasMore.value = rows.length >= 30
    firstId.value = rows[0].id
    await nextTick()
    if (el) el.scrollTop = el.scrollHeight - keepHeight
  } catch (e) {
    // 拦截器已提示
  }
}

async function removeConversation(sid) {
  if (!window.confirm('删除这个会话？聊天记录将一并清除。')) return
  try {
    await api.delete(`/ai/conversations/${sid}`)
    conversations.value = conversations.value.filter((c) => c.sessionId !== sid)
    if (activeId.value === sid) {
      if (conversations.value.length) {
        await selectConversation(conversations.value[0].sessionId)
      } else {
        await createConversation()
      }
    }
  } catch (e) {
    // 拦截器已提示
  }
}

async function send(preset) {
  const text = (preset ?? input.value).trim()
  if (!text || loading.value) return
  if (!activeId.value) await createConversation()
  if (!activeId.value) return
  input.value = ''
  loading.value = true

  const history = messages.value
    .filter((m) => m.role === 'user' || m.role === 'assistant')
    .slice(-8)
    .map((m) => ({ role: m.role, content: m.content }))

  messages.value.push({ role: 'user', content: text })
  const bubble = reactive({
    role: 'assistant',
    content: '',
    steps: [],
    options: [],
    movies: [],
    followUps: [],
    draft: null,
    openSteps: false,
    live: true,
    streaming: true,
  })
  messages.value.push(bubble)
  await scrollBottom()

  try {
    await readStream(text, history, bubble)
    if (!bubble.content) throw new Error('EMPTY')
  } catch (e) {
    bubble.content = bubble.content || '这次没连上助手，稍后再试一次。'
  } finally {
    bubble.streaming = false
    loading.value = false
    if (bubble.draft) {
      scrollToDraftCard()
    } else {
      await scrollBottom()
    }
    refreshActiveTitle(text)
  }
}

async function readStream(text, history, bubble) {
  const resp = await fetch('/api/ai/agent/chat/stream', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ message: text, history, conversationId: activeId.value }),
  })
  if (!resp.ok || !resp.body) throw new Error('STREAM')
  const reader = resp.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  while (true) {
    const { value, done } = await reader.read()
    if (done) break
    buffer += decoder.decode(value, { stream: true }).replace(/\r/g, '')
    let sep
    while ((sep = buffer.indexOf('\n\n')) >= 0) {
      const frame = buffer.slice(0, sep)
      buffer = buffer.slice(sep + 2)
      applyFrame(frame, bubble)
    }
  }
}

function applyFrame(frame, bubble) {
  let event = 'message'
  const data = []
  for (const line of frame.split('\n')) {
    if (line.startsWith('event:')) event = line.slice(6).trim()
    else if (line.startsWith('data:')) data.push(line.slice(5).trim())
  }
  if (!data.length) return
  let payload
  try {
    payload = JSON.parse(data.join('\n'))
  } catch (e) {
    return
  }
  if (event === 'step') {
    bubble.steps.push(payload)
  } else if (event === 'delta') {
    bubble.content += payload.text || ''
  } else if (event === 'reset') {
    bubble.content = ''
  } else if (event === 'meta') {
    if (Array.isArray(payload.steps) && payload.steps.length) {
      bubble.steps = payload.steps
    }
    bubble.options = payload.options || []
    bubble.movies = payload.movies || []
    bubble.followUps = payload.followUps || []
    bubble.draft = payload.draft || null
  } else if (event === 'done' && payload.answer) {
    bubble.content = payload.answer
  } else if (event === 'error') {
    bubble.content = payload.message || '服务暂时不可用'
  }
}

/** 历史消息里 tool 行存着步骤 JSON，回放时还原成步骤/场次/草稿 */
function parseToolSteps(content) {
  try {
    const arr = JSON.parse(content)
    return Array.isArray(arr) ? arr : []
  } catch (e) {
    return []
  }
}

function today() {
  const d = new Date()
  d.setMinutes(d.getMinutes() - d.getTimezoneOffset())
  return d.toISOString().slice(0, 10)
}

function lastWith(steps, key) {
  for (let i = steps.length - 1; i >= 0; i--) {
    const v = steps[i][key]
    if (Array.isArray(v) && v.length) return v
  }
  return null
}

function toMessages(rows) {
  const out = []
  let pendingSteps = null
  const now = today()
  for (const row of rows) {
    if (row.role === 'tool') {
      pendingSteps = parseToolSteps(row.content)
      continue
    }
    const msg = { id: row.id, role: row.role, content: row.content }
    if (row.role === 'assistant' && pendingSteps && pendingSteps.length) {
      msg.steps = pendingSteps
      msg.openSteps = false
      const shows = lastWith(pendingSteps, 'screenings') || lastWith(pendingSteps, 'nextAvailable')
      if (shows) {
        // 过期的场次不再给可点按钮，避免点进空白选座页
        msg.options = shows.filter((o) => !o.date || o.date >= now)
      }
      const movies = lastWith(pendingSteps, 'movies')
      if (movies) msg.movies = movies
      for (let i = pendingSteps.length - 1; i >= 0; i--) {
        if (pendingSteps[i].draft) {
          const draft = pendingSteps[i].draft
          msg.draft = { ...draft, expired: !!draft.date && draft.date < now, replay: true }
          break
        }
      }
      pendingSteps = null
    } else if (row.role === 'user') {
      pendingSteps = null
    }
    out.push(msg)
  }
  return out
}

function pickMovie(movie) {
  if (!movie || !movie.title) return
  send(`《${movie.title}》有哪些场次？`)
}

function pickShow(option) {
  if (!option || !option.screeningId) return
  openBuy({
    screeningId: option.screeningId,
    movie: option.movie,
    date: option.date,
    time: option.time,
    hall: option.hall,
    unitPrice: option.price,
    count: 1,
    remaining: option.remaining,
  })
}

function openBuy(draft) {
  if (!draft) return
  buyDraft.value = draft
  showBuy.value = true
}

function goSeat(draft) {
  const url = draft.seatUrl || (draft.screeningId ? `/seat/${draft.screeningId}` : '')
  if (url) router.push(url)
}

function goMovie(draft) {
  if (draft.movieId) router.push(`/detail/${draft.movieId}`)
}

function goOrders() {
  router.push('/account/orders')
}

function goLogin() {
  router.push('/login')
}

function refreshActiveTitle(text) {
  const conv = conversations.value.find((c) => c.sessionId === activeId.value)
  if (conv) {
    if (!conv.title || conv.title === '新对话') conv.title = text.slice(0, 26)
    conv.msg_count = (conv.msg_count || 0) + 2
    conv.updated_at = new Date().toISOString().slice(0, 19).replace('T', ' ')
    conversations.value = [conv, ...conversations.value.filter((c) => c !== conv)]
  }
}

async function scrollBottom() {
  await nextTick()
  if (bodyRef.value) bodyRef.value.scrollTop = bodyRef.value.scrollHeight
}

/** 出现草稿时滚到卡片顶部，让海报/场次/操作按钮先进入视野，而不是直接落到座位图底部 */
function scrollToDraftCard() {
  nextTick(() => {
    const list = bodyRef.value
    if (!list) return
    const bubbles = list.querySelectorAll('.ai-bubble')
    const last = bubbles[bubbles.length - 1]
    if (!last) {
      list.scrollTop = list.scrollHeight
      return
    }
    const top = last.getBoundingClientRect().top - list.getBoundingClientRect().top
      + list.scrollTop - 12
    list.scrollTo({ top: Math.max(0, top), behavior: 'smooth' })
  })
}

function shortTime(value) {
  if (!value) return '刚刚'
  return String(value).replace('T', ' ').slice(5, 16)
}
</script>

<style scoped>
.ai-chat-page {
  display: grid;
  grid-template-columns: 264px minmax(0, 1fr);
  gap: 18px;
  height: calc(100vh - 150px);
  min-height: 520px;
  padding: 18px 28px 26px;
  box-sizing: border-box;
  color: var(--color-text);
}
.conv-side {
  display: flex;
  flex-direction: column;
  gap: 12px;
  background: var(--color-bg-card);
  border: 1px solid var(--color-border);
  border-radius: 16px;
  padding: 14px;
  min-height: 0;
}
.new-btn {
  border: none;
  border-radius: 10px;
  padding: 10px 12px;
  background: var(--gradient-primary);
  color: #fff;
  font-weight: 600;
  cursor: pointer;
}
.conv-search {
  border: 1px solid var(--color-border);
  border-radius: 8px;
  background: var(--color-bg-input);
  color: var(--color-text);
  padding: 8px 10px;
  font-size: 0.8rem;
}
.load-more {
  text-align: center;
}
.load-more button {
  border: 1px solid var(--color-border);
  background: transparent;
  color: var(--color-text-muted);
  border-radius: 999px;
  padding: 4px 12px;
  font-size: 0.75rem;
  cursor: pointer;
}
.conv-list {
  flex: 1;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.conv-item {
  position: relative;
  padding: 10px 34px 10px 10px;
  border-radius: 10px;
  cursor: pointer;
  border: 1px solid transparent;
}
.conv-item:hover {
  background: rgba(255, 255, 255, 0.05);
}
.conv-item.active {
  background: rgba(229, 9, 20, 0.12);
  border-color: rgba(229, 9, 20, 0.45);
}
.conv-title {
  font-size: 0.9rem;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.conv-meta {
  margin-top: 4px;
  font-size: 0.72rem;
  color: var(--color-text-muted);
}
.conv-del {
  position: absolute;
  right: 6px;
  top: 50%;
  transform: translateY(-50%);
  border: none;
  background: transparent;
  cursor: pointer;
  opacity: 0.5;
}
.conv-del:hover {
  opacity: 1;
}
.conv-empty {
  font-size: 0.75rem;
  color: var(--color-text-muted);
}
.chat-main {
  display: flex;
  flex-direction: column;
  min-height: 0;
  background: var(--color-bg-card);
  border: 1px solid var(--color-border);
  border-radius: 16px;
  overflow: hidden;
}
.chat-head {
  display: flex;
  align-items: center;
  padding: 14px 20px;
  border-bottom: 1px solid var(--color-border);
}
.chat-head h2 {
  margin: 0;
  font-size: 1.05rem;
}
.chat-body {
  flex: 1;
  overflow-y: auto;
  padding: 18px 20px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.chat-empty {
  margin: auto;
  text-align: center;
  color: var(--color-text-muted);
}
.empty-icon {
  font-size: 2rem;
}
.suggests {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  justify-content: center;
  margin-top: 12px;
}
.suggests button {
  border: 1px solid var(--color-border);
  background: transparent;
  color: var(--color-text);
  padding: 6px 12px;
  border-radius: 999px;
  cursor: pointer;
  font-size: 0.8rem;
}
.msg {
  display: flex;
  max-width: 100%;
}
.msg.assistant {
  align-self: stretch;
}
.msg.user {
  align-self: flex-end;
  max-width: 78%;
}
.bubble {
  background: var(--color-bg-secondary);
  border: 1px solid var(--color-border);
  border-radius: 4px 14px 14px 14px;
  padding: 12px 16px;
  font-size: 0.9rem;
  line-height: 1.75;
  max-width: 100%;
  min-width: 0;
}
.msg.assistant .bubble {
  width: 100%;
}
.msg.user .bubble {
  background: rgba(229, 9, 20, 0.22);
  border-color: rgba(229, 9, 20, 0.5);
  border-radius: 14px 4px 14px 14px;
  color: #ffffff;
}
.msg.user .bubble .content {
  color: #ffffff;
}
.content {
  white-space: pre-wrap;
  word-break: break-word;
}
.steps {
  margin-bottom: 8px;
}
.steps-toggle {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  border: 1px solid rgba(255, 183, 77, 0.3);
  background: rgba(255, 183, 77, 0.08);
  color: var(--color-accent-gold);
  font-size: 0.72rem;
  padding: 3px 10px;
  border-radius: 999px;
  cursor: pointer;
}
.steps-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--color-accent-gold);
}
.steps-caret {
  opacity: 0.7;
}
.step-list {
  list-style: none;
  margin: 8px 0 0;
  padding: 10px 12px;
  border-radius: 10px;
  background: rgba(0, 0, 0, 0.18);
  border: 1px solid var(--color-border);
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.step-list li {
  display: flex;
  gap: 8px;
  font-size: 0.74rem;
  line-height: 1.5;
}
.step-name {
  flex: none;
  color: var(--color-accent-gold);
}
.step-sum {
  color: var(--color-text-muted);
  word-break: break-word;
}
.chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 10px;
}
.chip {
  border: 1px solid var(--color-border);
  background: rgba(255, 255, 255, 0.04);
  color: var(--color-text);
  border-radius: 999px;
  padding: 5px 12px;
  font-size: 0.78rem;
  cursor: pointer;
  transition: border-color 0.15s, background 0.15s;
}
.chip:hover {
  border-color: rgba(229, 9, 20, 0.55);
  background: rgba(229, 9, 20, 0.1);
}
.movie-chip {
  border-color: rgba(255, 183, 77, 0.3);
}
.follow-chip {
  color: var(--color-text-muted);
  font-size: 0.76rem;
}
.shows {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(148px, 1fr));
  gap: 8px;
  margin-top: 10px;
}
.show-card {
  display: grid;
  grid-template-columns: auto 1fr;
  grid-template-areas:
    'time price'
    'hall remain';
  gap: 2px 8px;
  align-items: baseline;
  text-align: left;
  border: 1px solid var(--color-border);
  background: rgba(255, 255, 255, 0.04);
  color: var(--color-text);
  border-radius: 10px;
  padding: 9px 11px;
  cursor: pointer;
  transition: border-color 0.15s, background 0.15s;
}
.show-card:hover {
  border-color: rgba(229, 9, 20, 0.55);
  background: rgba(229, 9, 20, 0.1);
}
.show-time {
  grid-area: time;
  font-weight: 700;
  font-size: 0.95rem;
}
.show-price {
  grid-area: price;
  text-align: right;
  color: var(--color-accent-gold);
}
.show-hall,
.show-remain {
  font-size: 0.72rem;
  color: var(--color-text-muted);
}
.show-hall {
  grid-area: hall;
}
.show-remain {
  grid-area: remain;
  text-align: right;
}
.draft-card :deep(.seatmap) {
  max-width: 540px;
  margin: 10px auto 0;
}
.draft-card :deep(.seatmap) {
  max-width: 540px;
  margin: 10px auto 0;
}
.draft-card {
  margin-top: 12px;
  border: 1px solid rgba(229, 9, 20, 0.35);
  border-radius: 12px;
  padding: 12px;
  background: rgba(229, 9, 20, 0.06);
}
.draft-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}
.draft-movie {
  font-weight: 700;
}
.draft-sub {
  margin-top: 3px;
  font-size: 0.76rem;
  color: var(--color-text-muted);
}
.draft-tag {
  flex: none;
  font-size: 0.68rem;
  padding: 2px 8px;
  border-radius: 999px;
  border: 1px solid rgba(255, 183, 77, 0.4);
  color: var(--color-accent-gold);
}
.draft-tag.expired {
  border-color: var(--color-border);
  color: var(--color-text-muted);
}
.draft-tag.expired {
  border-color: var(--color-border);
  color: var(--color-text-muted);
}
.draft-money {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 10px 0 8px;
  font-size: 0.8rem;
  color: var(--color-text-muted);
}
.draft-money strong {
  font-size: 1rem;
  color: var(--color-accent-gold);
}
.draft-go {
  display: block;
  margin-left: auto;
  border: none;
  border-radius: 9px;
  padding: 8px 18px;
  background: var(--gradient-primary);
  color: #fff;
  font-weight: 600;
  cursor: pointer;
  margin-bottom: 10px;
}
.draft-go:hover {
  filter: brightness(1.08);
}
.draft-go.ghost {
  background: transparent;
  border: 1px solid rgba(229, 9, 20, 0.55);
  color: #ff6b73;
}
.draft-go.ghost {
  background: transparent;
  border: 1px solid rgba(229, 9, 20, 0.55);
  color: #ff6b73;
}
.draft-tip {
  margin: 8px 0 0;
  font-size: 0.72rem;
  color: var(--color-text-muted);
}
.ai-note {
  margin-top: 8px;
  font-size: 0.68rem;
  color: var(--color-text-muted);
  opacity: 0.8;
}
.caret {
  animation: blink 1s steps(1) infinite;
}
@keyframes blink {
  50% { opacity: 0; }
}
.chat-input {
  display: flex;
  gap: 10px;
  padding: 12px 16px 16px;
  border-top: 1px solid var(--color-border);
}
.conv-search::placeholder,
.chat-input textarea::placeholder {
  color: #9e9e9e;
}
.chat-input textarea {
  flex: 1;
  resize: none;
  border-radius: 10px;
  border: 1px solid var(--color-border);
  background: var(--color-bg-input);
  color: var(--color-text);
  padding: 10px 12px;
  font-family: inherit;
  font-size: 0.9rem;
}
.chat-input button {
  align-self: flex-end;
  border: none;
  border-radius: 10px;
  padding: 10px 20px;
  background: var(--gradient-primary);
  color: #fff;
  font-weight: 600;
  cursor: pointer;
}
.chat-input button:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}
@media (max-width: 900px) {
  .ai-chat-page {
    grid-template-columns: 1fr;
    height: auto;
  }
  .conv-side {
    max-height: 240px;
  }
  .chat-main {
    min-height: 520px;
  }
}
</style>
