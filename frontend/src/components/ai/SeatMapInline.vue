<template>
  <div class="seatmap">
    <div class="sm-head">
      <span class="sm-hall">{{ hall || '座位图' }}</span>
      <span class="sm-avail">{{ loading ? '加载中…' : `可选 ${available} 座` }}</span>
    </div>

    <div v-if="loaded" class="sm-screen">银 幕</div>

    <div
      v-if="loaded"
      class="sm-grid"
      :style="{ gridTemplateColumns: `repeat(${cols}, 1fr)` }"
    >
      <button
        v-for="s in seats"
        :key="s.label"
        class="sm-seat"
        :class="[s.status, { picked: picked.includes(s.label), rec: recommended.includes(s.label) }]"
        :style="seatStyle(s)"
        :disabled="s.status !== 'free'"
        :title="seatTitle(s)"
        @click="toggle(s)"
      ><span v-if="picked.includes(s.label)" class="sm-tick">✓</span></button>
    </div>

    <div v-if="error" class="sm-error">{{ error }}</div>

    <div v-if="loaded" class="sm-legend">
      <span><i class="dot free" />可选</span>
      <span><i class="dot picked" />已选</span>
      <span><i class="dot sold" />已售</span>
      <span><i class="dot locked" />已锁</span>
    </div>

    <div v-if="loaded" class="sm-score">
      <span class="sm-score-bar" />
      <span class="sm-score-tip">评分低 → 高</span>
      <span v-if="topSeat" class="sm-score-top">
        最高 {{ Math.round(topSeat.score) }} 分 · {{ topSeat.label }}
      </span>
    </div>
    <div v-if="loaded" class="sm-formula">评分 = 位置 50% + 视角 35% + 邻座舒适 15%</div>

    <div v-if="loaded && !order" class="sm-foot">
      <span class="sm-sum">{{ picked.length }} 座 · ¥{{ total }}</span>
      <button class="sm-ghost" @click="picked = []">清空</button>
      <button class="sm-primary" :disabled="!picked.length || submitting" @click="submit">
        {{ submitting ? '提交中…' : '确认选座' }}
      </button>
    </div>

    <div v-if="order" class="sm-done">
      <div class="sm-done-title">订单 #{{ order.id }} 已生成</div>
      <div class="sm-done-row">{{ order.seatNumber }} · ¥{{ order.totalPrice }}</div>
      <div class="sm-done-row muted">状态：待支付</div>
      <button class="sm-primary" @click="$emit('pay')">去付款</button>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import api from '@/utils/api'

const props = defineProps({
  screeningId: { type: Number, required: true },
  count: { type: Number, default: 2 },
  zone: { type: String, default: '' },
  price: { type: Number, default: 0 },
})

const emit = defineEmits(['pay', 'loaded'])

const loading = ref(true)
const error = ref('')
const hall = ref('')
const cols = ref(12)
const seats = ref([])
const picked = ref([])
const recommended = ref([])
const available = ref(0)
const submitting = ref(false)
const order = ref(null)

const loaded = computed(() => seats.value.length > 0 && !error.value)
const total = computed(() => (Number(props.price || 0) * picked.value.length).toFixed(2))

/** 可选座位的评分区间，用于把分数拉成色阶（不同厅排数不同，不能写死） */
const scoreRange = computed(() => {
  const arr = seats.value.filter((s) => s.status === 'free').map((s) => Number(s.score) || 0)
  if (!arr.length) {
    return { low: 20, high: 100 }
  }
  return { low: Math.min(...arr), high: Math.max(...arr) }
})

const topSeat = computed(() => {
  let best = null
  for (const s of seats.value) {
    if (s.status !== 'free') continue
    if (!best || (Number(s.score) || 0) > (Number(best.score) || 0)) best = s
  }
  return best
})

/** 与论文插图《座位评分热力图》同一套配色：低分蓝灰 → 高分红（此处压暗，避免和选中的亮红混淆） */
function scoreColor(score) {
  const { low, high } = scoreRange.value
  const t = Math.max(0, Math.min(1, (Number(score) - low) / Math.max(high - low, 1e-6)))
  const r = Math.round(58 + (167 - 58) * t)
  const g = Math.round(66 + (45 - 66) * t)
  const b = Math.round(82 + (52 - 82) * t)
  return `rgb(${r},${g},${b})`
}

function seatStyle(seat) {
  // 选中态交给 class（亮红），其余可选座位按评分着色
  if (picked.value.includes(seat.label) || seat.status !== 'free') {
    return {}
  }
  return { background: scoreColor(seat.score) }
}

function seatTitle(seat) {
  const score = seat.score == null ? '' : ` · 评分 ${seat.score}`
  const rec = recommended.value.includes(seat.label) ? ' · AI 推荐' : ''
  return `${seat.label}${score}${rec}`
}

onMounted(load)

async function load() {
  loading.value = true
  error.value = ''
  try {
    const res = await api.get(`/ai/agent/seatmap/${props.screeningId}`, {
      params: { count: props.count || 2, zone: props.zone || undefined },
    })
    hall.value = res.data.hall
    cols.value = res.data.cols || 12
    seats.value = res.data.seats || []
    available.value = res.data.available || 0
    // 默认把 AI 推荐的座位勾上，用户能直接确认
    recommended.value = [...(res.data.recommended || [])]
    picked.value = [...recommended.value]
  } catch (e) {
    error.value = e?.message || '座位加载失败'
  } finally {
    loading.value = false
    // 座位图渲染后通知父级滚到底，否则确认按钮会被面板裁掉
    emit('loaded')
  }
}

function toggle(seat) {
  if (seat.status !== 'free') {
    return
  }
  const idx = picked.value.indexOf(seat.label)
  if (idx >= 0) {
    picked.value.splice(idx, 1)
  } else if (picked.value.length < 6) {
    picked.value.push(seat.label)
  }
}

async function submit() {
  if (!picked.value.length) {
    return
  }
  submitting.value = true
  error.value = ''
  try {
    const res = await api.post('/orders', {
      screeningId: props.screeningId,
      seatNumbers: [...picked.value],
    })
    order.value = res.data
  } catch (e) {
    const msg = String(e?.message || '')
    error.value = msg.includes('登录') ? '请先登录后再选座下单' : msg || '下单失败'
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.seatmap {
  margin-top: 10px;
  padding: 10px 12px 12px;
  border: 1px solid #333;
  border-radius: 10px;
  background: #202020;
}

.sm-head {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  font-size: 12px;
  color: #ddd;
  margin-bottom: 8px;
}

.sm-hall {
  font-weight: 500;
}

.sm-avail {
  color: #8a8a8a;
  font-size: 11px;
}

.sm-screen {
  margin: 0 auto 8px;
  width: 70%;
  text-align: center;
  font-size: 10px;
  letter-spacing: 4px;
  color: #777;
  border-top: 2px solid #444;
  border-radius: 50% 50% 0 0 / 6px 6px 0 0;
  padding-top: 3px;
}

.sm-grid {
  display: grid;
  gap: 3px;
  justify-content: center;
}

.sm-seat {
  height: 16px;
  padding: 0;
  border: none;
  border-radius: 3px;
  background: #2f2f2f;
  cursor: pointer;
  transition: background 0.12s, transform 0.12s;
  display: flex;
  align-items: center;
  justify-content: center;
}

.sm-seat:hover:not(:disabled) {
  filter: brightness(1.45);
  transform: scale(1.15);
}

.sm-seat.sold {
  background: #5a5a5a;
  cursor: not-allowed;
}

.sm-seat.locked {
  background: #3a3a3a;
  box-shadow: inset 0 0 0 1px #6a6a6a;
  cursor: not-allowed;
}

.sm-seat.rec:not(.picked) {
  box-shadow: inset 0 0 0 1px rgba(255, 255, 255, 0.55);
}

.sm-seat.picked {
  background: #e50914;
  box-shadow: inset 0 0 0 1px rgba(255, 255, 255, 0.75);
}

.sm-tick {
  font-size: 9px;
  line-height: 1;
  color: #fff;
}

.sm-legend {
  display: flex;
  gap: 12px;
  margin-top: 8px;
  font-size: 10px;
  color: #888;
}

.sm-legend .dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 2px;
  margin-right: 4px;
  vertical-align: middle;
}

.dot.free {
  background: linear-gradient(90deg, rgb(58, 66, 82), rgb(167, 45, 52));
}

.dot.picked {
  background: #e50914;
}

.dot.sold {
  background: #5a5a5a;
}

.dot.locked {
  background: #3a3a3a;
  box-shadow: inset 0 0 0 1px #6a6a6a;
}

.sm-score {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 6px;
  font-size: 10px;
  color: #8a8a8a;
}

.sm-score-bar {
  width: 46px;
  height: 6px;
  border-radius: 3px;
  background: linear-gradient(90deg, rgb(58, 66, 82), rgb(167, 45, 52));
}

.sm-score-tip {
  color: #6f6f6f;
}

.sm-score-top {
  margin-left: auto;
  color: #c9c9c9;
}

.sm-formula {
  margin-top: 4px;
  font-size: 10px;
  color: #5f5f5f;
}

.sm-foot {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 10px;
}

.sm-sum {
  flex: 1;
  font-size: 12px;
  color: #e6e6e6;
}

.sm-ghost {
  background: transparent;
  border: 1px solid #3a3a3a;
  color: #bbb;
  font-size: 12px;
  padding: 4px 10px;
  border-radius: 6px;
  cursor: pointer;
}

.sm-primary {
  background: #e50914;
  border: none;
  color: #fff;
  font-size: 12px;
  padding: 5px 12px;
  border-radius: 6px;
  cursor: pointer;
}

.sm-primary:disabled {
  background: #4a1f21;
  color: #a97b7c;
  cursor: not-allowed;
}

.sm-error {
  margin-top: 8px;
  font-size: 11px;
  color: #ff8a80;
}

.sm-done {
  margin-top: 10px;
  border-top: 1px dashed #3a3a3a;
  padding-top: 8px;
  font-size: 12px;
}

.sm-done-title {
  color: #7ee08a;
  margin-bottom: 4px;
}

.sm-done-row {
  color: #ddd;
  margin-bottom: 2px;
}

.sm-done-row.muted {
  color: #888;
}

.sm-done .sm-primary {
  margin-top: 8px;
}
</style>
