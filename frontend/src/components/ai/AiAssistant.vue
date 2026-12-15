<template>
  <div class="ai-cs" :class="{ 'seat-offset-wrap': onSeatPage }">
    <transition name="panel">
      <section v-if="open" class="panel">
        <header class="panel-head">
          <div class="head-left">
            <span class="avatar">AI</span>
            <div>
              <strong>AI 助手</strong>
              <em>{{ tab === 'qa' ? '平台规则问答' : '帮你查片、选场、建单' }}</em>
            </div>
          </div>
          <div class="head-actions">
            <router-link class="full-link" to="/assistant" @click="open = false">全部对话</router-link>
            <button class="close" @click="open = false">✕</button>
          </div>
        </header>

        <div class="tabs">
          <button :class="['tab', { active: tab === 'qa' }]" @click="switchTab('qa')">规则问答</button>
          <button :class="['tab', { active: tab === 'agent' }]" @click="switchTab('agent')">购票助手</button>
        </div>

        <div ref="listRef" class="messages">
          <div v-for="(m, i) in currentMessages" :key="tab + i" :class="['msg', m.role]">
            <AiMessageBody
              :message="m"
              @pick-movie="pickMovie"
              @pick-option="pickOption"
              @buy="openBuy"
              @pay="goOrders"
              @suggest="send"
              @open-movie="goMovie"
              @loaded="scrollToBottom"
            />
          </div>

          <div v-if="currentLoading && tab === 'qa'" class="msg assistant">
            <div class="bubble typing"><i /><i /><i /></div>
          </div>
        </div>

        <div v-if="!currentMessages.length" class="quick">
          <button v-for="q in quickQuestions" :key="q" @click="send(q)">{{ q }}</button>
        </div>

        <div class="ai-policy-bar">
          <span>AI 内容可能不准确，请核对订单页</span>
          <button @click="openPolicy">服务说明</button>
          <button @click="openReport">举报</button>
        </div>

        <footer class="panel-foot">
          <input
            v-model="draft"
            :placeholder="tab === 'qa' ? '问点规则问题，回车发送' : '直接说想看的片子和时间'"
            :disabled="currentLoading"
            @keyup.enter="send()"
          />
          <button class="send" :disabled="currentLoading || !draft.trim()" @click="send()">发送</button>
        </footer>
      </section>
    </transition>

    <button class="fab" :class="{ active: open, 'seat-offset': onSeatPage }" @click="toggle">
      <span v-if="!open" class="fab-label">
        <span class="fab-dot" />
        AI 购票助手
      </span>
      <span v-else>收起</span>
    </button>

    <AiBuyModal
      v-model:show="showBuy"
      :draft="buyDraft"
      @go-seat="goSeat"
      @go-orders="goOrders"
      @need-login="goLogin"
    />

    <n-modal v-model:show="showPolicy" preset="card" title="AI 服务说明" style="max-width: 520px;">
      <div class="policy-body">
        <p><strong>用途：</strong>{{ policy.purpose || '影片推荐、购票咨询、规则问答' }}</p>
        <p><strong>适用人群：</strong>{{ policy.audience || '16 周岁以上用户；未成年人应在监护人指导下使用' }}</p>
        <p><strong>内容标识：</strong>{{ policy.label || '内容由 AI 生成，仅供参考' }}</p>
        <p><strong>模型服务：</strong>{{ policy.provider || 'DeepSeek' }}</p>
        <p v-if="policy.privacy"><strong>数据说明：</strong>对话内容会脱敏（手机号/身份证/邮箱/银行卡）后保存
          {{ policy.privacy.retentionDays }} 天，你可随时删除自己的记录。</p>
        <p v-if="policy.report"><strong>投诉处理：</strong>{{ policy.report.sla }}</p>
        <p class="policy-dim">生成内容可能存在偏差，涉及退款、发票等以人工客服处理结果为准。</p>
      </div>
    </n-modal>

    <n-modal v-model:show="showReport" preset="card" title="举报 / 反馈" style="max-width: 460px;">
      <div class="report-body">
        <n-select v-model:value="reportForm.type" :options="reportTypes" placeholder="问题类型" />
        <n-input v-model:value="reportForm.content" type="textarea" :rows="4"
                 placeholder="请描述具体问题，例如回答内容不当、信息错误等" maxlength="1000" show-count />
        <n-input v-model:value="reportForm.contact" placeholder="联系方式（选填）" />
        <p v-if="reportDone" class="report-done">已提交，我们会在 3 个工作日内处理。</p>
      </div>
      <template #footer>
        <n-space justify="end">
          <n-button @click="showReport = false">取消</n-button>
          <n-button type="error" :loading="reportSending" @click="submitReport">提交</n-button>
        </n-space>
      </template>
    </n-modal>
  </div>
</template>

<script setup>
import { ref, computed, nextTick, reactive } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import api from '@/utils/api'
import AiMessageBody from './AiMessageBody.vue'
import AiBuyModal from './AiBuyModal.vue'

const router = useRouter()
const route = useRoute()
// 选座页底部有固定的下单栏，悬浮按钮上移避免挡住“确认下单”
const onSeatPage = computed(() => route.path.startsWith('/seat/'))

// ---------- AI 合规：服务说明与举报 ----------
const showPolicy = ref(false)
const showReport = ref(false)
const policy = ref({})
const reportSending = ref(false)
const reportDone = ref(false)
const reportTypes = ['内容违规', '回答错误', '隐私问题', '其他'].map((t) => ({ label: t, value: t }))
const reportForm = reactive({ type: '内容违规', content: '', contact: '' })

async function openPolicy() {
  showPolicy.value = true
  if (!policy.value.purpose) {
    try {
      const res = await api.get('/ai/policy')
      policy.value = res.data || {}
    } catch (e) {
      console.error('加载服务说明失败', e)
    }
  }
}

function openReport() {
  reportDone.value = false
  showReport.value = true
}

async function submitReport() {
  if (reportForm.content.trim().length < 5) return
  reportSending.value = true
  try {
    await api.post('/ai/report', { ...reportForm })
    reportDone.value = true
    reportForm.content = ''
  } catch (e) {
    console.error('提交举报失败', e)
  } finally {
    reportSending.value = false
  }
}

const open = ref(false)
const tab = ref('qa')
const draft = ref('')
const listRef = ref(null)

const qaMessages = ref([])
const agentMessages = ref([])
const qaLoading = ref(false)
const agentLoading = ref(false)

const currentMessages = computed(() => (tab.value === 'qa' ? qaMessages.value : agentMessages.value))
const currentLoading = computed(() => (tab.value === 'qa' ? qaLoading.value : agentLoading.value))

const quickQuestions = computed(() =>
  tab.value === 'qa'
    ? ['退票要提前多久？', '儿童票怎么算？', '发票怎么开？', '积分怎么抵扣？']
    : ['今晚有什么片子？', '推荐一部适合我的片', '我的订单到哪了？', '《流浪地球2》口碑怎么样？']
)

function toggle() {
  open.value = !open.value
  if (open.value) {
    nextTick(scrollToBottom)
  }
}

function goSeat(draft) {
  if (!draft) {
    return
  }
  const url = draft.seatUrl || (draft.screeningId ? `/seat/${draft.screeningId}` : '')
  if (!url) {
    return
  }
  open.value = false
  router.push(url)
}

function goMovie(draft) {
  if (draft?.movieId) {
    open.value = false
    router.push(`/detail/${draft.movieId}`)
  }
}

const showBuy = ref(false)
const buyDraft = ref(null)

function openBuy(draft) {
  if (!draft) {
    return
  }
  buyDraft.value = draft
  showBuy.value = true
}

/** 点影片标签：自动追问该片场次，沿用上文里的日期 */
function pickMovie(movie) {
  if (!movie || !movie.title) {
    return
  }
  send(`《${movie.title}》有哪些场次？`)
}

/** 从 AI 列出的场次里点选一个，直接进入确认面板 */
function pickOption(option) {
  if (!option) {
    return
  }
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

function goOrders() {
  showBuy.value = false
  open.value = false
  router.push('/account/orders')
}

function goLogin() {
  showBuy.value = false
  open.value = false
  router.push('/login')
}

function switchTab(next) {
  tab.value = next
  nextTick(scrollToBottom)
}

async function scrollToBottom() {
  await nextTick()
  if (listRef.value) {
    listRef.value.scrollTop = listRef.value.scrollHeight
  }
}

async function send(text) {
  const question = (text || draft.value).trim()
  if (!question || currentLoading.value) {
    return
  }
  draft.value = ''

  if (tab.value === 'qa') {
    await sendQa(question)
  } else {
    await sendAgent(question)
  }
}

async function sendQa(question) {
  qaMessages.value.push({ role: 'user', content: question })
  qaLoading.value = true
  await scrollToBottom()

  try {
    const res = await api.post('/ai/qa', { question })
    qaMessages.value.push({
      role: 'assistant',
      content: res.data.answer,
      refs: res.data.fallback && !res.data.degraded ? [] : res.data.refs,
    })
  } catch (e) {
    qaMessages.value.push({ role: 'assistant', content: e?.message || '服务暂时不可用，请稍后再试' })
  } finally {
    qaLoading.value = false
    await scrollToBottom()
  }
}

async function sendAgent(question) {
  const history = agentMessages.value
    .slice(-6)
    .map((m) => ({ role: m.role, content: m.content }))

  agentMessages.value.push({ role: 'user', content: question })
  agentLoading.value = true

  // 先占一个空气泡，流式内容往里填，用户能立刻看到"正在查询"
  const bubble = reactive({
    role: 'assistant',
    content: '',
    steps: [],
    options: [],
    movies: [],
    followUps: [],
    draft: null,
    streaming: true,
  })
  agentMessages.value.push(bubble)
  await scrollToBottom()

  try {
    await readAgentStream(question, history, bubble)
    if (!bubble.content) {
      throw new Error('EMPTY_STREAM')
    }
  } catch (e) {
    // 流式不可用时退回一次性接口，功能不受影响
    agentMessages.value.pop()
    try {
      const res = await api.post('/ai/agent/chat', { message: question, history })
      agentMessages.value.push({
        role: 'assistant',
        content: res.data.answer,
        steps: res.data.steps || [],
        options: res.data.options || [],
        movies: res.data.movies || [],
        followUps: res.data.followUps || [],
        draft: res.data.draft || null,
      })
    } catch (err) {
      agentMessages.value.push({
        role: 'assistant',
        content: err?.message || '查询失败，请稍后再试',
      })
    }
  } finally {
    bubble.streaming = false
    agentLoading.value = false
    await scrollToBottom()
  }
}

/** 读 SSE：逐段解析 event/data，按事件类型更新气泡 */
async function readAgentStream(question, history, bubble) {
  const resp = await fetch('/api/ai/agent/chat/stream', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ message: question, history }),
  })
  if (!resp.ok || !resp.body) {
    throw new Error('STREAM_UNAVAILABLE')
  }

  const reader = resp.body.getReader()
  const decoder = new TextDecoder('utf-8')
  let buffer = ''
  let failed = false
  let lastScroll = 0

  while (true) {
    const { value, done } = await reader.read()
    if (done) {
      break
    }
    buffer += decoder.decode(value, { stream: true }).replace(/\r/g, '')
    let sep
    while ((sep = buffer.indexOf('\n\n')) >= 0) {
      const frame = buffer.slice(0, sep)
      buffer = buffer.slice(sep + 2)
      const evt = parseSseFrame(frame)
      if (!evt) {
        continue
      }
      applyAgentEvent(evt, bubble)
      if (evt.event === 'error') {
        failed = true
      }
      // 逐字滚动太频繁会卡，节流到约 8 帧一次
      if (evt.event !== 'delta' || Date.now() - lastScroll > 120) {
        lastScroll = Date.now()
        scrollToBottom()
      }
    }
  }
  if (failed && !bubble.content) {
    throw new Error('STREAM_ERROR')
  }
}

function parseSseFrame(frame) {
  let event = 'message'
  const data = []
  for (const line of frame.split('\n')) {
    if (line.startsWith('event:')) {
      event = line.slice(6).trim()
    } else if (line.startsWith('data:')) {
      data.push(line.slice(5).trim())
    }
  }
  if (!data.length) {
    return null
  }
  try {
    return { event, data: JSON.parse(data.join('\n')) }
  } catch (e) {
    return null
  }
}

function applyAgentEvent(evt, bubble) {
  const d = evt.data || {}
  if (evt.event === 'step') {
    bubble.steps.push(d)
  } else if (evt.event === 'delta') {
    bubble.content += d.text || ''
  } else if (evt.event === 'reset') {
    bubble.content = ''
  } else if (evt.event === 'meta') {
    if (Array.isArray(d.steps)) {
      bubble.steps = d.steps
    }
    bubble.options = d.options || []
    bubble.movies = d.movies || []
    bubble.followUps = d.followUps || []
    bubble.draft = d.draft || null
  } else if (evt.event === 'done') {
    if (d.answer) {
      bubble.content = d.answer
    }
  } else if (evt.event === 'error') {
    bubble.content = d.message || '服务暂时不可用，请稍后再试'
  }
}
</script>

<style scoped>
.ai-cs {
  position: fixed;
  right: 28px;
  bottom: 28px;
  z-index: 1200;
}

.ai-cs.seat-offset-wrap {
  bottom: 148px;
}

.fab {
  height: 46px;
  padding: 0 22px;
  border-radius: 23px;
  border: none;
  cursor: pointer;
  background: #e50914;
  color: #fff;
  font-size: 14px;
  font-weight: 600;
  letter-spacing: 0.3px;
  display: flex;
  align-items: center;
  gap: 9px;
  box-shadow: 0 8px 24px rgba(229, 9, 20, 0.45);
  transition: transform 0.18s, box-shadow 0.18s, background 0.18s;
}

.fab-label {
  display: flex;
  align-items: center;
  gap: 9px;
}

.fab-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #fff;
  box-shadow: 0 0 0 0 rgba(255, 255, 255, 0.7);
  animation: pulse 2s infinite;
}

@keyframes pulse {
  0% { box-shadow: 0 0 0 0 rgba(255, 255, 255, 0.6); }
  70% { box-shadow: 0 0 0 7px rgba(255, 255, 255, 0); }
  100% { box-shadow: 0 0 0 0 rgba(255, 255, 255, 0); }
}

.fab:hover {
  transform: translateY(-2px);
  box-shadow: 0 12px 28px rgba(229, 9, 20, 0.55);
}

.fab.active {
  background: #333;
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.45);
  font-size: 13px;
  padding: 0 18px;
}

.panel {
  position: absolute;
  right: 0;
  bottom: 62px;
  width: min(480px, calc(100vw - 40px));
  max-height: min(720px, calc(100vh - 120px));
  display: flex;
  flex-direction: column;
  background: #1c1c1c;
  border: 1px solid #3a3a3a;
  border-radius: 14px;
  overflow: hidden;
  box-shadow: 0 18px 50px rgba(0, 0, 0, 0.6);
}

.head-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}
.full-link {
  font-size: 0.72rem;
  color: var(--color-accent-gold);
  text-decoration: none;
  border: 1px solid rgba(255, 183, 77, 0.35);
  padding: 3px 8px;
  border-radius: 999px;
}
.full-link:hover {
  background: rgba(255, 183, 77, 0.12);
}
.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 16px 10px;
}

.head-left {
  display: flex;
  align-items: center;
  gap: 10px;
}

.avatar {
  width: 32px;
  height: 32px;
  border-radius: 50%;
  background: rgba(229, 9, 20, 0.15);
  color: #ff6b6b;
  font-size: 12px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
}

.head-left strong {
  display: block;
  font-size: 13.5px;
  color: #fff;
}

.head-left em {
  font-style: normal;
  font-size: 11px;
  color: #888;
}

.close {
  background: none;
  border: none;
  color: #888;
  cursor: pointer;
  font-size: 14px;
}

.tabs {
  display: flex;
  gap: 4px;
  padding: 0 16px;
  border-bottom: 1px solid #2e2e2e;
}

.tab {
  background: none;
  border: none;
  color: #888;
  font-size: 12.5px;
  padding: 8px 10px;
  cursor: pointer;
  border-bottom: 2px solid transparent;
  margin-bottom: -1px;
}

.tab.active {
  color: #fff;
  border-bottom-color: #e50914;
}

.messages {
  flex: 1;
  overflow-y: auto;
  padding: 16px;
  display: flex;
  flex-direction: column;
  gap: 12px;
  scroll-behavior: smooth;
  scrollbar-width: thin;
  scrollbar-color: #3a3a3a transparent;
}

.messages::-webkit-scrollbar {
  width: 6px;
}

.messages::-webkit-scrollbar-track {
  background: transparent;
}

.messages::-webkit-scrollbar-thumb {
  background: #3a3a3a;
  border-radius: 3px;
}

.messages::-webkit-scrollbar-thumb:hover {
  background: #4a4a4a;
}

.msg {
  display: flex;
}

.msg.user {
  justify-content: flex-end;
}

.bubble {
  max-width: 86%;
  padding: 10px 13px;
  border-radius: 12px;
  background: #262626;
  color: #e6e6e6;
  font-size: 13px;
  line-height: 1.7;
}

.bubble.streaming .stream-text::after {
  content: '▍';
  margin-left: 2px;
  color: #e50914;
  animation: caret 1s steps(2) infinite;
}

.writing {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 2px 0 4px;
}

.w-line {
  height: 10px;
  border-radius: 5px;
  background: linear-gradient(90deg, #2a2a2a 0%, #3a3a3a 40%, #2a2a2a 80%);
  background-size: 240% 100%;
  animation: shimmer 1.5s linear infinite;
}

.w-line.short {
  width: 58%;
}

.w-tip {
  font-size: 12px;
  color: #8a8a8a;
}

@keyframes shimmer {
  from {
    background-position: 140% 0;
  }
  to {
    background-position: -40% 0;
  }
}

@keyframes caret {
  50% {
    opacity: 0;
  }
}

.msg.user .bubble {
  background: #e50914;
  color: #fff;
}

.bubble p {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-word;
}

.steps {
  margin-top: 8px;
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.step {
  font-size: 11px;
  color: #8ab4f8;
  background: rgba(138, 180, 248, 0.12);
  padding: 2px 7px;
  border-radius: 5px;
}

.refs {
  margin-top: 8px;
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.ref {
  font-size: 11px;
  color: #ffb74d;
  background: rgba(255, 183, 77, 0.12);
  padding: 2px 7px;
  border-radius: 5px;
}

.options {
  margin-top: 9px;
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.opt {
  background: rgba(229, 9, 20, 0.1);
  border: 1px solid rgba(229, 9, 20, 0.3);
  color: #ff8a80;
  font-size: 11.5px;
  padding: 4px 9px;
  border-radius: 14px;
  cursor: pointer;
}

.opt:hover {
  background: rgba(229, 9, 20, 0.2);
  color: #fff;
}

.suggests {
  margin-top: 8px;
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.suggest {
  background: rgba(255, 255, 255, 0.04);
  border: 1px dashed rgba(255, 255, 255, 0.26);
  color: #c9cdd6;
  font-size: 11.5px;
  padding: 4px 9px;
  border-radius: 14px;
  cursor: pointer;
}

.suggest:hover {
  border-color: rgba(229, 9, 20, 0.6);
  color: #fff;
}

.draft {
  margin-top: 10px;
  border: 1px solid rgba(229, 9, 20, 0.35);
  background: rgba(229, 9, 20, 0.06);
  border-radius: 10px;
  padding: 10px 12px;
}

.draft-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 6px;
}

.draft-title {
  font-size: 13px;
  font-weight: 600;
  color: #fff;
}

.draft-tag {
  font-size: 10.5px;
  color: #ff8a80;
  border: 1px solid rgba(255, 138, 128, 0.4);
  border-radius: 4px;
  padding: 1px 5px;
}

.draft-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12px;
  color: #ccc;
  padding: 2px 0;
}

.draft-row strong {
  color: #ff6b6b;
  font-size: 13px;
}

.draft-go {
  margin-top: 8px;
  width: 100%;
  background: #e50914;
  border: none;
  color: #fff;
  font-size: 12.5px;
  padding: 7px 0;
  border-radius: 7px;
  cursor: pointer;
}

.draft-go:hover {
  background: #ff0a16;
}

.draft-tip {
  margin: 6px 0 0;
  font-size: 11px;
  color: #7d7d7d;
}

.buy-body {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.buy-movie {
  font-size: 16px;
  font-weight: 600;
  color: #fff;
  margin-bottom: 4px;
}

.buy-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 13px;
  color: #aaa;
}

.buy-row b {
  color: #fff;
  font-weight: 500;
}

.buy-row.total {
  margin-top: 4px;
  padding-top: 9px;
  border-top: 1px dashed #333;
}

.buy-row.total b {
  color: #ff6b6b;
  font-size: 17px;
}

.zone-pick {
  display: flex;
  gap: 6px;
}

.zone-pick button {
  background: transparent;
  border: 1px solid #3a3a3a;
  color: #bbb;
  font-size: 12px;
  padding: 4px 12px;
  border-radius: 14px;
  cursor: pointer;
}

.zone-pick button.on {
  border-color: #e50914;
  color: #fff;
  background: rgba(229, 9, 20, 0.15);
}

.buy-note {
  margin: 12px 0 0;
  font-size: 12px;
  line-height: 1.7;
  color: #888;
}

.buy-foot {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}

.typing {
  display: flex;
  gap: 4px;
  align-items: center;
}

.typing i {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #777;
  animation: blink 1.2s infinite;
}

.typing i:nth-child(2) {
  animation-delay: 0.2s;
}

.typing i:nth-child(3) {
  animation-delay: 0.4s;
}

@keyframes blink {
  0%, 60%, 100% { opacity: 0.3; }
  30% { opacity: 1; }
}

.quick {
  padding: 0 16px 12px;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.quick button {
  background: #262626;
  border: 1px solid #333;
  color: #bbb;
  font-size: 12px;
  padding: 6px 10px;
  border-radius: 16px;
  cursor: pointer;
}

.quick button:hover {
  border-color: #e50914;
  color: #fff;
}

.panel-foot {
  display: flex;
  gap: 8px;
  padding: 12px 14px;
  border-top: 1px solid #2e2e2e;
}

.panel-foot input {
  flex: 1;
  background: #141414;
  border: 1px solid #333;
  border-radius: 8px;
  padding: 9px 12px;
  color: #eee;
  font-size: 13px;
  outline: none;
}

.panel-foot input:focus {
  border-color: #e50914;
}

.send {
  background: #e50914;
  border: none;
  color: #fff;
  padding: 0 16px;
  border-radius: 8px;
  cursor: pointer;
  font-size: 13px;
}

.send:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.panel-enter-active,
.panel-leave-active {
  transition: opacity 0.18s, transform 0.18s;
}

.panel-enter-from,
.panel-leave-to {
  opacity: 0;
  transform: translateY(8px);
}

@media (max-width: 480px) {
  .panel {
    width: calc(100vw - 32px);
    right: -12px;
  }
}
.ai-label {
  margin-top: 6px;
  font-size: 0.64rem;
  color: #7f7f7f;
  letter-spacing: 0.04em;
}

.ai-policy-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 2px 16px 6px;
  font-size: 0.66rem;
  color: #6f6f6f;
}
.ai-policy-bar span { flex: 1; }
.ai-policy-bar button {
  background: none;
  border: none;
  color: #8e8e8e;
  font-size: 0.66rem;
  cursor: pointer;
  text-decoration: underline;
  padding: 0;
}
.ai-policy-bar button:hover { color: #e0666c; }

.policy-body, .report-body { display: flex; flex-direction: column; gap: 10px; }
.policy-body p { margin: 0; font-size: 0.85rem; line-height: 1.6; color: #d8d8d8; }
.policy-dim { color: #8a8a8a !important; font-size: 0.78rem !important; }
.report-done { margin: 0; color: #18a058; font-size: 0.82rem; }
</style>
