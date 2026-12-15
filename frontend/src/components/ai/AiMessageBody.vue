<template>
  <div class="ai-bubble" :class="[message.role, { streaming: message.streaming }]">
    <p v-if="message.content" class="stream-text">{{ message.content }}<span v-if="message.streaming" class="caret">▍</span></p>
    <div v-else-if="message.streaming" class="writing">
      <span class="w-line"></span>
      <span class="w-line short"></span>
      <span class="w-tip">{{ steps.length ? '已查到结果，正在整理回答…' : '正在理解你问的问题…' }}</span>
    </div>

    <div v-if="steps.length" class="steps">
      <span v-for="(s, i) in steps" :key="i" class="step">{{ s.label || s.tool }} · {{ s.summary }}</span>
    </div>

    <div v-if="message.refs && message.refs.length" class="refs">
      <span v-for="(r, i) in message.refs" :key="i" class="ref">《{{ r.doc }}·{{ r.heading }}》</span>
    </div>

    <div v-if="message.movies && message.movies.length" class="options">
      <button v-for="(mv, i) in message.movies.slice(0, 6)" :key="'mv' + i" type="button" class="opt" @click="$emit('pick-movie', mv)">
        🎬 {{ mv.title }}
      </button>
    </div>

    <div v-if="message.options && message.options.length" class="options">
      <button v-for="(o, i) in message.options.slice(0, 6)" :key="'op' + i" type="button" class="opt" @click="$emit('pick-option', o)">
        {{ o.time }} · {{ o.hall }} · ¥{{ o.price }}
        <template v-if="o.remaining != null"> · 剩 {{ o.remaining }}</template>
      </button>
    </div>

    <div v-if="message.draft" class="draft">
      <div class="draft-head">
        <span class="draft-title">{{ message.draft.movie }}</span>
        <span class="draft-tag" :class="{ muted: message.draft.expired || message.draft.replay }">
          {{ message.draft.expired ? '历史草稿 · 已过期' : (message.draft.replay ? '历史草稿' : '草稿 · 未锁座') }}
        </span>
      </div>
      <div class="draft-sub">
        {{ message.draft.date }} {{ message.draft.time }} · {{ message.draft.hall }}
        <template v-if="message.draft.zoneLabel"> · {{ message.draft.zoneLabel }}</template>
      </div>
      <div class="draft-row">
        <span>{{ message.draft.count }} 张 × ¥{{ message.draft.unitPrice }}</span>
        <strong>¥{{ message.draft.total }}</strong>
      </div>

      <div class="draft-actions">
        <button v-if="message.draft.replay" type="button" class="draft-go ghost" @click="$emit('open-movie', message.draft)">
          查看这部电影 →
        </button>
        <button v-else-if="message.draft.expired" type="button" class="draft-go" disabled>已过期</button>
        <template v-else>
          <button type="button" class="draft-go" @click="focusSeat">在线选座 ↓</button>
          <button type="button" class="draft-link" @click="$emit('buy', message.draft)">系统自动分配</button>
        </template>
      </div>

      <div v-if="isLive" ref="seatRef" class="seat-wrap">
        <SeatMapInline
          :screening-id="message.draft.screeningId"
          :count="message.draft.count || 2"
          :zone="message.draft.zone || ''"
          :price="Number(message.draft.unitPrice) || 0"
          @pay="$emit('pay')"
          @loaded="$emit('loaded')"
        />
      </div>

      <p class="draft-tip">
        {{ message.draft.expired
          ? '这场已经过了，草稿只作记录，不能再下单。'
          : (message.draft.replay
            ? '历史草稿不锁座，实际场次与座位以详情页为准。'
            : '在上面点座位即可直接下单；也可以「系统自动分配」，按偏好选区域。') }}
      </p>
    </div>

    <div v-if="message.followUps && message.followUps.length && !message.streaming" class="suggests">
      <button v-for="(q, i) in message.followUps" :key="'q' + i" type="button" class="suggest" @click="$emit('suggest', q)">
        {{ q }}
      </button>
    </div>

    <div v-if="message.role === 'assistant' && message.content && !message.streaming" class="ai-label">
      AI 生成 · 仅供参考
    </div>
  </div>
</template>

<script setup>
import { computed, nextTick, ref } from 'vue'
import SeatMapInline from './SeatMapInline.vue'

const props = defineProps({
  message: { type: Object, required: true },
})

defineEmits(['pick-movie', 'pick-option', 'buy', 'pay', 'suggest', 'open-movie', 'loaded'])

const seatRef = ref(null)
const steps = computed(() => (props.message?.steps || []).filter((s) => s.tool !== '__think'))

const isLive = computed(() => {
  const draft = props.message?.draft
  return !!(draft && draft.screeningId && !draft.expired && !draft.replay)
})

function focusSeat() {
  nextTick(() => {
    seatRef.value?.scrollIntoView({ behavior: 'smooth', block: 'center' })
  })
}
</script>

<style scoped>
.ai-bubble {
  /* 助手消息统一占满可用宽度，避免按最长行收缩导致每条宽度不一、换行参差 */
  width: 100%;
  max-width: min(820px, 100%);
  padding: 12px 14px;
  border-radius: 14px;
  border: 1px solid #2b2b2b;
  background: #1b1b1b;
  color: #e8e8e8;
  font-size: 0.9rem;
  line-height: 1.72;
}

.ai-bubble.user {
  width: fit-content;
  max-width: min(680px, 82%);
  margin-left: auto;
  background: linear-gradient(135deg, #741118, #430b0f);
  border-color: #8a2027;
}

.stream-text {
  margin: 0;
  white-space: pre-wrap;
  word-break: break-word;
}

.caret {
  display: inline-block;
  margin-left: 2px;
  color: #ff6b6b;
  animation: caret 1s steps(2) infinite;
}

@keyframes caret {
  50% { opacity: 0; }
}

.writing {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px;
  padding: 2px 0;
}

.w-line {
  display: block;
  width: 180px;
  height: 8px;
  border-radius: 4px;
  background: linear-gradient(90deg, #2a2a2a, #3a3a3a, #2a2a2a);
  background-size: 200% 100%;
  animation: shimmer 1.4s infinite;
}

.w-line.short {
  width: 110px;
}

.w-tip {
  width: 100%;
  color: #8a8a8a;
  font-size: 0.72rem;
}

@keyframes shimmer {
  0% { background-position: 200% 0; }
  100% { background-position: -200% 0; }
}

.steps {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 10px;
}

.step {
  padding: 2px 8px;
  border-radius: 999px;
  border: 1px solid #333;
  color: #9c9c9c;
  font-size: 0.68rem;
  line-height: 1.6;
}

.refs {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 8px;
}

.ref {
  color: #9aa7bd;
  font-size: 0.7rem;
}

.options {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 10px;
}

.opt {
  border: 1px solid #3a3a3a;
  background: #232323;
  color: #d8d8d8;
  border-radius: 8px;
  padding: 5px 9px;
  font-size: 0.74rem;
  cursor: pointer;
  transition: border-color 0.18s, color 0.18s;
}

.opt:hover {
  border-color: #e50914;
  color: #fff;
}

.draft {
  margin-top: 10px;
  padding: 11px 12px;
  border: 1px solid #3a2b2b;
  border-radius: 10px;
  background: #141414;
}

.draft-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.draft-title {
  color: #fff;
  font-size: 0.88rem;
  font-weight: 600;
}

.draft-tag {
  flex: none;
  padding: 1px 7px;
  border-radius: 999px;
  border: 1px solid #6b2525;
  color: #ff8a8a;
  font-size: 0.64rem;
}

.draft-tag.muted {
  border-color: #3a3a3a;
  color: #8a8a8a;
}

.draft-sub {
  margin-top: 5px;
  color: #9a9a9a;
  font-size: 0.72rem;
}

.draft-row {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 10px;
  margin-top: 6px;
  color: #b8b8b8;
  font-size: 0.76rem;
}

.draft-row strong {
  color: #ffb74d;
  font-size: 0.92rem;
}

.draft-actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  margin-top: 9px;
}

.draft-go {
  border: 0;
  border-radius: 8px;
  background: #e50914;
  color: #fff;
  padding: 6px 11px;
  font-size: 0.74rem;
  cursor: pointer;
}

.draft-go:hover {
  background: #f22;
}

.draft-go:disabled {
  background: #3a3a3a;
  color: #888;
  cursor: default;
}

.draft-go.ghost {
  background: transparent;
  border: 1px solid #3a3a3a;
  color: #cfcfcf;
}

.draft-link {
  border: 0;
  background: transparent;
  color: #8fb4ff;
  font-size: 0.72rem;
  cursor: pointer;
  padding: 4px 0;
}

.seat-wrap {
  margin-top: 10px;
}

.draft-tip {
  margin: 8px 0 0;
  color: #7f7f7f;
  font-size: 0.68rem;
  line-height: 1.6;
}

.suggests {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 10px;
}

.suggest {
  border: 1px solid #3a3a3a;
  background: #202020;
  color: #cfcfcf;
  border-radius: 999px;
  padding: 4px 10px;
  font-size: 0.7rem;
  cursor: pointer;
}

.suggest:hover {
  border-color: #e50914;
  color: #fff;
}

.ai-label {
  margin-top: 8px;
  color: #6f6f6f;
  font-size: 0.64rem;
}

@media (max-width: 520px) {
  .ai-bubble {
    max-width: 100%;
    padding: 10px 11px;
  }
}
</style>
