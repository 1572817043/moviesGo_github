<template>
  <n-modal
    :show="show"
    preset="card"
    :title="result ? '已加入订单' : '确认购票'"
    :style="{ width: '440px' }"
    :bordered="false"
    @update:show="(value) => $emit('update:show', value)"
  >
    <div v-if="draft && !result" class="buy-body">
      <div class="buy-movie">{{ draft.movie }}</div>
      <div class="buy-row"><span>场次</span><b>{{ draft.date }} {{ draft.time }}</b></div>
      <div class="buy-row"><span>影厅</span><b>{{ draft.hall }}</b></div>
      <div class="buy-row">
        <span>座位偏好</span>
        <div class="zone-pick">
          <button
            v-for="z in zones"
            :key="z.value"
            type="button"
            :class="{ on: zone === z.value }"
            @click="zone = z.value"
          >{{ z.label }}</button>
        </div>
      </div>
      <template v-if="zone !== 'self'">
        <div class="buy-row">
          <span>张数</span>
          <n-input-number v-model:value="count" :min="1" :max="6" size="small" style="width: 100px" />
        </div>
        <div class="buy-row"><span>单价</span><b>¥{{ draft.unitPrice }}</b></div>
        <div class="buy-row total"><span>合计</span><b>¥{{ total }}</b></div>
      </template>
      <p class="buy-note">
        {{ zone === 'self'
          ? '将跳转到选座页，由你自行挑选具体座位。'
          : `座位由系统在${zoneLabel}区域自动分配，订单先进入「待支付」，请在「我的订单」里完成付款。` }}
      </p>
    </div>

    <div v-if="result" class="buy-body">
      <div class="buy-movie">{{ draft?.movie }}</div>
      <div class="buy-row"><span>订单号</span><b>#{{ result.orderId }}</b></div>
      <div class="buy-row"><span>座位</span><b>{{ (result.seats || []).join('、') }}</b></div>
      <div class="buy-row total"><span>待支付</span><b>¥{{ result.totalPrice }}</b></div>
      <p class="buy-note">订单已生成，尚未付款。前往「我的订单」完成支付后即出票。</p>
    </div>

    <template #footer>
      <div class="buy-foot">
        <template v-if="!result">
          <n-button @click="$emit('update:show', false)">再想想</n-button>
          <n-button type="primary" :loading="buying" @click="confirm">
            {{ zone === 'self' ? '去选座' : '确认下单' }}
          </n-button>
        </template>
        <template v-else>
          <n-button @click="$emit('update:show', false)">留在此页</n-button>
          <n-button type="primary" @click="goOrders">去付款</n-button>
        </template>
      </div>
    </template>
  </n-modal>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import api from '@/utils/api'

const props = defineProps({
  show: { type: Boolean, default: false },
  draft: { type: Object, default: null },
})

const emit = defineEmits(['update:show', 'go-seat', 'go-orders', 'need-login'])

const zones = [
  { label: '前排', value: 'front' },
  { label: '中间', value: 'middle' },
  { label: '后排', value: 'back' },
  { label: '自选', value: 'self' },
]

const zone = ref('middle')
const count = ref(1)
const buying = ref(false)
const result = ref(null)

const zoneLabel = computed(() => zones.find((z) => z.value === zone.value)?.label || '中间')
const total = computed(() => {
  const unit = Number(props.draft?.unitPrice || 0)
  return (unit * (count.value || 1)).toFixed(2)
})

watch(
  () => [props.show, props.draft],
  ([show]) => {
    if (!show) return
    result.value = null
    zone.value = props.draft?.zone || 'middle'
    count.value = props.draft?.count || 1
  },
  { immediate: true }
)

async function confirm() {
  if (!props.draft) return
  if (zone.value === 'self') {
    emit('go-seat', props.draft)
    emit('update:show', false)
    return
  }
  buying.value = true
  try {
    const res = await api.post('/ai/agent/order', {
      screeningId: props.draft.screeningId,
      count: count.value,
      zone: zone.value,
    })
    result.value = res.data
  } catch (e) {
    if (String(e?.message || '').includes('登录')) {
      emit('update:show', false)
      emit('need-login')
    }
  } finally {
    buying.value = false
  }
}

function goOrders() {
  emit('update:show', false)
  emit('go-orders')
}
</script>

<style scoped>
.buy-body {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.buy-movie {
  color: #fff;
  font-size: 1rem;
  font-weight: 600;
  margin-bottom: 2px;
}

.buy-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  color: #9a9a9a;
  font-size: 0.8rem;
}

.buy-row b {
  color: #e8e8e8;
  font-weight: 500;
}

.buy-row.total b {
  color: #ffb74d;
  font-size: 1rem;
}

.zone-pick {
  display: flex;
  gap: 6px;
}

.zone-pick button {
  border: 1px solid #3a3a3a;
  background: #202020;
  color: #c9c9c9;
  border-radius: 999px;
  padding: 3px 9px;
  font-size: 0.72rem;
  cursor: pointer;
}

.zone-pick button.on {
  border-color: #e50914;
  background: rgba(229, 9, 20, 0.16);
  color: #fff;
}

.buy-note {
  margin: 4px 0 0;
  color: #7f7f7f;
  font-size: 0.72rem;
  line-height: 1.7;
}

.buy-foot {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
</style>
