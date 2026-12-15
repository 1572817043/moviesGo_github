<template>
  <div class="orders-page">
    <h3 class="page-title">📦 我的订单</h3>

    <div v-if="orders.length" class="order-list">
      <n-card v-for="o in orders" :key="o.id" class="order-card">
        <div class="order-top">
          <div class="order-movie-info">
            <h4>
              <router-link :to="`/detail/${o.movieId}`">{{ o.movieTitle || '未知电影' }}</router-link>
            </h4>
            <p class="order-meta">
              <span>场次 #{{ o.screeningId }}</span>
              <span class="dot-sep">·</span>
              <span>{{ o.seatNumber }}</span>
              <span class="dot-sep">·</span>
              <span class="order-price">¥{{ o.totalPrice }}</span>
            </p>
            <div v-if="o.changeDue > 0" class="change-due">待补差价 ¥{{ o.changeDue }} · 支付后重新出票</div>
            <div v-if="o.ticketCode && ['ticketed', 'completed'].includes(o.status?.toLowerCase())" class="ticket-code">
              <span class="tc-label">取票码</span>
              <strong class="tc-num">{{ o.ticketCode }}</strong>
              <button class="tc-copy" @click="copyCode(o.ticketCode)">复制</button>
            </div>
          </div>
          <div class="order-status-area">
            <span class="status-badge" :class="statusClass(o.status)">
              <span class="status-dot"></span>
              {{ statusLabel(o.status) }}
            </span>
            <p class="order-time">{{ o.createTime?.replace('T', ' ') }}</p>
          </div>
        </div>

        <div class="order-timeline">
          <div
            v-for="(node, idx) in timelineNodes(o)"
            :key="node.key"
            class="tl-node"
            :class="{ active: node.active, first: idx === 0 }"
          >
            <div class="tl-icon">
              <span class="tl-icon-inner">{{ node.active ? '✓' : (idx + 1) }}</span>
            </div>
            <div class="tl-content">
              <span class="tl-label">{{ node.label }}</span>
              <span class="tl-time">{{ node.time || '—' }}</span>
            </div>
          </div>
        </div>

        <div v-if="o.status?.toLowerCase() === 'pending' || o.status?.toLowerCase() === 'paid'" class="order-actions">
          <n-button v-if="o.status?.toLowerCase() === 'pending'" size="small" type="error" @click="cancelOrder(o)">
            取消订单
          </n-button>
          <n-button v-if="o.status?.toLowerCase() === 'pending'" size="small" type="warning" @click="payOrder(o)">
            去支付
          </n-button>
        </div>

        <div v-if="canChange(o)" class="order-actions">
          <n-button size="small" quaternary type="info" @click="openChange(o)">申请改签</n-button>
        </div>

        <div v-if="canRefund(o)" class="order-actions">
          <n-button size="small" type="error" ghost @click="openRefund(o)">申请退票</n-button>
        </div>

        <div v-if="canInvoice(o) || invoiceOf(o.id)" class="order-invoice">
          <template v-if="!invoiceOf(o.id)">
            <n-button size="tiny" quaternary type="info" @click="openInvoice(o)">申请电子发票</n-button>
          </template>
          <span v-else class="inv-state" :class="invoiceOf(o.id).status">
            {{ invoiceOf(o.id).status === 'issued' ? '发票已开具' : '发票申请中' }}
            <em v-if="invoiceOf(o.id).issuedAt">· {{ invoiceOf(o.id).issuedAt.slice(0, 10) }}</em>
          </span>
        </div>
      </n-card>
    </div>


    <div v-else class="empty-state">
      <div class="icon">📭</div>
      <h3>暂无订单记录</h3>
      <n-button type="error" @click="$router.push('/movies')">去看看电影</n-button>
    </div>

    <n-modal v-model:show="showChange" preset="card" title="申请改签" :style="{ width: '640px' }" :bordered="false">
      <div v-if="changeOptions.length" class="change-list">
        <button
          v-for="c in changeOptions"
          :key="c.screeningId"
          class="change-item"
          :class="{ on: changeId === c.screeningId }"
          @click="changeId = c.screeningId"
        >
          <span class="ci-time">{{ c.date }} {{ c.time }}</span>
          <span class="ci-hall">{{ c.hall }}</span>
          <span class="ci-seat">余 {{ c.remaining }}</span>
          <span class="ci-diff" :class="{ up: c.diff > 0, down: c.diff < 0 }">
            {{ c.diff > 0 ? '+¥' + c.diff : c.diff < 0 ? '−¥' + Math.abs(c.diff) : '无差价' }}
          </span>
        </button>
      </div>
      <div v-else class="change-empty">暂无可改签场次（需同影片、开场前 2 小时以上、余座充足）</div>
      <p class="change-tip">改签免手续费；需补差价时订单转待支付，补款后重新出票；降价差额原路退回。每单限改一次。</p>
      <template #footer>
        <div style="display:flex;justify-content:flex-end;gap:8px">
          <n-button size="small" @click="showChange = false">取消</n-button>
          <n-button size="small" type="primary" :loading="changeLoading" :disabled="!changeId" @click="submitChange">
            确认改签
          </n-button>
        </div>
      </template>
    </n-modal>

    <n-modal v-model:show="showRefund" preset="card" title="申请退票" :style="{ width: '400px' }" :bordered="false">
      <div v-if="refundInfo" class="refund-box">
        <div class="rf-row"><span>订单号</span><b>#{{ refundInfo.orderId }}</b></div>
        <div class="rf-row"><span>票面金额</span><b>¥{{ refundInfo.totalPrice }}</b></div>
        <div class="rf-row"><span>手续费</span><b class="rf-fee">¥{{ refundInfo.refundFee }}</b></div>
        <div class="rf-row total"><span>预计退款</span><b>¥{{ refundInfo.refundAmount }}</b></div>
        <p class="rf-policy">{{ refundInfo.message }}</p>
        <p class="rf-tip">退款将原路退回，座位同时释放；退票后取票码立即失效。</p>
      </div>
      <template #footer>
        <div style="display:flex;justify-content:flex-end;gap:8px">
          <n-button size="small" @click="showRefund = false">再想想</n-button>
          <n-button size="small" type="error" :loading="refundLoading" :disabled="!refundInfo?.refundable" @click="submitRefund">
            确认退票
          </n-button>
        </div>
      </template>
    </n-modal>

    <n-modal v-model:show="showInvoice" preset="card" title="申请电子发票" :style="{ width: '420px' }" :bordered="false">
      <div class="inv-form">
        <label>抬头类型</label>
        <n-radio-group v-model:value="invoiceForm.titleType" size="small">
          <n-radio value="personal">个人</n-radio>
          <n-radio value="company">单位</n-radio>
        </n-radio-group>
        <label>发票抬头</label>
        <n-input v-model:value="invoiceForm.title" placeholder="个人姓名或单位名称" size="small" />
        <template v-if="invoiceForm.titleType === 'company'">
          <label>纳税人识别号</label>
          <n-input v-model:value="invoiceForm.taxNo" placeholder="单位抬头必填" size="small" />
        </template>
        <label>接收邮箱</label>
        <n-input v-model:value="invoiceForm.email" placeholder="用于接收电子发票，可不填" size="small" />
        <p class="inv-amount">开票金额 <b>¥{{ invoiceForm.amount }}</b> · 开具后不可修改</p>
      </div>
      <template #footer>
        <div style="display:flex;justify-content:flex-end;gap:8px">
          <n-button size="small" @click="showInvoice = false">取消</n-button>
          <n-button size="small" type="primary" :loading="invoiceLoading" @click="submitInvoice">提交申请</n-button>
        </div>
      </template>
    </n-modal>

  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import api from '@/utils/api'
import { createDiscreteApi } from 'naive-ui'

const { message, dialog } = createDiscreteApi(['message', 'dialog'])

const orders = ref([])
const invoices = ref({})
const showInvoice = ref(false)
const invoiceLoading = ref(false)
const showChange = ref(false)
const changeOptions = ref([])
const changeId = ref(null)
const changeOrderId = ref(null)
const changeLoading = ref(false)

const showRefund = ref(false)
const refundLoading = ref(false)
const refundInfo = ref(null)

const invoiceForm = reactive({
  orderId: null,
  titleType: 'personal',
  title: '',
  taxNo: '',
  email: '',
  amount: 0,
})

function invoiceOf(orderId) {
  return invoices.value[orderId]
}

function canChange(order) {
  if (!['paid', 'ticketed'].includes(order.status?.toLowerCase())) {
    return false
  }
  if (Number(order.changeCount || 0) > 0) {
    return false
  }
  // 开场前 2 小时内不支持改签
  return order.showTime ? new Date(order.showTime) > new Date(Date.now() + 2 * 3600 * 1000) : false
}

async function openChange(order) {
  changeOrderId.value = order.id
  changeId.value = null
  try {
    const res = await api.get(`/orders/${order.id}/change-options`)
    changeOptions.value = res.data || []
    showChange.value = true
  } catch { /* handled */ }
}

async function submitChange() {
  if (!changeId.value) {
    return
  }
  changeLoading.value = true
  try {
    const res = await api.post(`/orders/${changeOrderId.value}/change`, { newScreeningId: changeId.value })
    message.success(res.message || '改签成功')
    showChange.value = false
    window.dispatchEvent(new Event('account:refresh'))
    fetchOrders()
  } catch { /* handled */ } finally {
    changeLoading.value = false
  }
}

function canRefund(order) {
  if (!['paid', 'ticketed'].includes(order.status?.toLowerCase())) {
    return false
  }
  // 改签后的订单不再支持退票（与退改签条款一致）
  if (Number(order.changeCount || 0) > 0) {
    return false
  }
  // 已开场的场次不显示退票入口，避免点进去才看到“无法退票”
  return order.showTime ? new Date(order.showTime) > new Date() : true
}

async function openRefund(order) {
  try {
    const res = await api.get(`/orders/${order.id}/refund-info`)
    refundInfo.value = res.data
    showRefund.value = true
  } catch { /* handled */ }
}

async function submitRefund() {
  if (!refundInfo.value?.refundable) {
    return
  }
  refundLoading.value = true
  try {
    await api.post(`/orders/${refundInfo.value.orderId}/refund`)
    message.success('退票成功，票款将原路退回')
    showRefund.value = false
    window.dispatchEvent(new Event('account:refresh'))
    fetchOrders()
  } catch { /* handled */ } finally {
    refundLoading.value = false
  }
}

function canInvoice(order) {
  return ['paid', 'ticketed', 'completed'].includes(order.status?.toLowerCase())
}

function openInvoice(order) {
  invoiceForm.orderId = order.id
  invoiceForm.titleType = 'personal'
  invoiceForm.title = ''
  invoiceForm.taxNo = ''
  invoiceForm.email = ''
  invoiceForm.amount = order.totalPrice
  showInvoice.value = true
}

async function submitInvoice() {
  if (!invoiceForm.title.trim()) {
    message.warning('请填写发票抬头')
    return
  }
  if (invoiceForm.titleType === 'company' && !invoiceForm.taxNo.trim()) {
    message.warning('单位抬头请填写纳税人识别号')
    return
  }
  invoiceLoading.value = true
  try {
    await api.post('/invoices', { ...invoiceForm })
    message.success('申请已提交，开具后可在这里查看')
    showInvoice.value = false
    fetchOrders()
  } catch { /* handled */ } finally {
    invoiceLoading.value = false
  }
}

const STATUS_MAP = {
  pending: { label: '待支付', cls: 'status-pending', desc: '订单已创建，等待支付' },
  paid: { label: '已支付', cls: 'status-paid', desc: '支付成功，等待出票' },
  ticketed: { label: '已出票', cls: 'status-ticketed', desc: '已出票，请按时观影' },
  completed: { label: '已完成', cls: 'status-completed', desc: '观影完成' },
  cancelled: { label: '已取消', cls: 'status-cancelled', desc: '订单已取消' },
  refunded: { label: '已退款', cls: 'status-cancelled', desc: '票款已按规则退回' },
}

async function copyCode(code) {
  try {
    await navigator.clipboard.writeText(code)
    message.success('取票码已复制')
  } catch {
    message.info('取票码：' + code)
  }
}

function statusLabel(status) {
  return STATUS_MAP[status?.toLowerCase()]?.label || status || '未知'
}

function statusClass(status) {
  return STATUS_MAP[status?.toLowerCase()]?.cls || 'status-pending'
}

function timelineNodes(order) {
  const s = order.status?.toLowerCase() || ''
  const nodes = [
    { key: 'created', label: '下单', time: order.createTime?.replace('T', ' ') || '', active: true },
    { key: 'paid', label: '支付', time: s === 'paid' || s === 'ticketed' || s === 'completed' ? (order.payTime || order.createTime?.replace('T', ' ')) : null, active: s === 'paid' || s === 'ticketed' || s === 'completed' },
    { key: 'ticketed', label: '出票', time: s === 'ticketed' || s === 'completed' ? (order.ticketTime || order.createTime?.replace('T', ' ')) : null, active: s === 'ticketed' || s === 'completed' },
    { key: 'completed', label: '完成', time: s === 'completed' ? (order.completeTime || order.createTime?.replace('T', ' ')) : null, active: s === 'completed' },
  ]

  if (s === 'cancelled') {
    nodes.forEach((n) => { n.active = n.key === 'created' })
    nodes.push({ key: 'cancelled', label: '已取消', time: order.cancelTime?.replace('T', ' ') || order.createTime?.replace('T', ' ') || '', active: true })
  }

  return nodes
}

async function cancelOrder(order) {
  dialog.warning({
    title: '取消订单',
    content: '确定要取消这个订单吗？取消后不可恢复。',
    positiveText: '确认取消',
    negativeText: '再想想',
    onPositiveClick: async () => {
      try {
        await api.put(`/orders/${order.id}/cancel`)
        message.success('订单已取消')
        fetchOrders()
      } catch { /* handled */ }
    },
  })
}

async function payOrder(order) {
  try {
    // 走正规支付接口（校验 pending 状态 + 订单归属），不再直接改订单状态
    await api.post(`/payment/pay/${order.id}`)
    message.success('支付成功！')
    window.dispatchEvent(new Event('account:refresh'))
    fetchOrders()
  } catch { /* handled */ }
}

async function fetchOrders() {
  try {
    const [orderRes, invoiceRes] = await Promise.all([
      api.get('/orders'),
      api.get('/invoices/my').catch(() => ({ data: [] })),
    ])
    orders.value = orderRes.data?.records || []
    const map = {}
    for (const inv of invoiceRes.data || []) {
      map[inv.orderId] = inv
    }
    invoices.value = map
  } catch { /* handled */ }
}

onMounted(() => {
  fetchOrders()
})
</script>

<style scoped>
.orders-page { 
  max-width: 900px; 
  margin: 0 auto; 
  padding: 32px 24px;
}

.page-title {
  font-size: 28px;
  font-weight: 800;
  color: var(--color-text);
  border: none;
  margin-bottom: 32px;
  padding: 0;
}

.order-card {
  margin-bottom: 24px;
  border: 1px solid #2d2d2d;
  border-radius: 16px;
  background: linear-gradient(145deg, #1a1a1a 0%, #161616 100%);
  transition: all 0.3s cubic-bezier(0.4, 0, 0.2, 1);
  overflow: hidden;
}

.order-card:hover {
  transform: translateY(-4px);
  box-shadow: 0 12px 40px rgba(0, 0, 0, 0.4), 0 0 0 1px rgba(229, 9, 20, 0.1);
  border-color: rgba(229, 9, 20, 0.3);
}

/* ===== 顶部信息 ===== */
.order-top { 
  display: flex; 
  justify-content: space-between; 
  align-items: flex-start; 
  margin-bottom: 20px;
  padding-bottom: 16px;
  border-bottom: 1px solid #2a2a2a;
}

.order-movie-info h4, .order-movie-info h4 a {
  color: #ffffff; 
  margin-bottom: 10px; 
  font-size: 1.15rem;
  font-weight: 700;
  transition: color 0.2s;
}

.order-movie-info h4 a:hover {
  color: #e50914;
}

.order-meta { 
  color: #999999; 
  font-size: 0.88rem; 
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.dot-sep { 
  margin: 0; 
  color: #444;
}

.order-price {
  color: var(--color-accent-gold);
  font-weight: 800;
  font-size: 1.05rem;
}

.ticket-code {
  margin-top: 10px;
  display: inline-flex;
  align-items: center;
  gap: 10px;
  padding: 6px 12px;
  border-radius: 8px;
  border: 1px dashed rgba(229, 9, 20, 0.45);
  background: rgba(229, 9, 20, 0.06);
}

.tc-label {
  font-size: 0.78rem;
  color: #b9b9b9;
  letter-spacing: 1px;
}

.tc-num {
  font-family: ui-monospace, Menlo, Consolas, monospace;
  font-size: 1.15rem;
  letter-spacing: 3px;
  color: #ff8a80;
}

.tc-copy {
  border: none;
  background: transparent;
  color: #b9b9b9;
  font-size: 0.78rem;
  cursor: pointer;
  text-decoration: underline;
}

.tc-copy:hover {
  color: #fff;
}

.order-invoice {
  margin-top: 10px;
  padding-top: 10px;
  border-top: 1px dashed rgba(255, 255, 255, 0.08);
}

.inv-state {
  font-size: 0.78rem;
  color: #8f8f8f;
}

.inv-state.issued {
  color: #6fcf97;
}

.inv-state em {
  font-style: normal;
  color: #6b6b6b;
}

.inv-form {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.inv-form label {
  font-size: 0.78rem;
  color: #9a9a9a;
  margin-top: 6px;
}

.inv-amount {
  margin-top: 10px;
  font-size: 0.82rem;
  color: #9a9a9a;
}

.inv-amount b {
  color: var(--color-accent-gold);
}

.change-due {
  margin-top: 10px;
  display: inline-block;
  padding: 5px 10px;
  border-radius: 6px;
  background: rgba(255, 159, 28, 0.12);
  border: 1px solid rgba(255, 159, 28, 0.35);
  color: #ffb74d;
  font-size: 0.78rem;
}

.change-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  max-height: 320px;
  overflow-y: auto;
}

.change-item {
  display: grid;
  grid-template-columns: 1.5fr 0.7fr 0.6fr 0.9fr;
  align-items: center;
  gap: 6px;
  padding: 9px 12px;
  border-radius: 8px;
  border: 1px solid rgba(255, 255, 255, 0.08);
  background: rgba(255, 255, 255, 0.03);
  color: #cfcfcf;
  font-size: 0.8rem;
  white-space: nowrap;
  cursor: pointer;
  text-align: left;
}

.change-item.on {
  border-color: rgba(229, 9, 20, 0.65);
  background: rgba(229, 9, 20, 0.1);
}

.ci-hall,
.ci-seat {
  color: #9a9a9a;
  font-size: 0.78rem;
}

.ci-diff {
  text-align: right;
  color: #9a9a9a;
  font-size: 0.78rem;
}

.ci-diff.up {
  color: #ff8a80;
}

.ci-diff.down {
  color: #6fcf97;
}

.change-empty {
  padding: 26px;
  text-align: center;
  color: #7a7a7a;
  font-size: 0.82rem;
}

.change-tip {
  margin: 12px 0 0;
  font-size: 0.74rem;
  color: #7f7f7f;
  line-height: 1.6;
}

.refund-box {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.rf-row {
  display: flex;
  justify-content: space-between;
  font-size: 0.86rem;
  color: #a8a8a8;
}

.rf-row b {
  color: #e8e8e8;
  font-weight: 600;
}

.rf-row.total b {
  color: var(--color-accent-gold);
  font-size: 1.1rem;
}

.rf-fee {
  color: #ff8a80 !important;
}

.rf-policy {
  margin: 4px 0 0;
  font-size: 0.78rem;
  color: #9a9a9a;
  padding: 8px 10px;
  border-radius: 6px;
  background: rgba(255, 255, 255, 0.04);
}

.rf-tip {
  margin: 0;
  font-size: 0.74rem;
  color: #6f6f6f;
}

.order-status-area { 
  text-align: right; 
  flex-shrink: 0;
}

.status-badge {
  display: inline-flex; 
  align-items: center; 
  gap: 8px;
  padding: 6px 16px; 
  border-radius: 24px; 
  font-size: 0.85rem; 
  font-weight: 700;
  letter-spacing: 0.3px;
}

.status-dot { 
  width: 8px; 
  height: 8px; 
  border-radius: 50%; 
  animation: pulse 2s infinite;
}

@keyframes pulse {
  0%, 100% { opacity: 1; transform: scale(1); }
  50% { opacity: 0.6; transform: scale(1.2); }
}

.status-pending { 
  background: rgba(255, 183, 77, 0.15); 
  border: 1px solid rgba(255, 183, 77, 0.4); 
  color: #ffb74d; 
}
.status-pending .status-dot { 
  background: #ffb74d; 
  box-shadow: 0 0 8px rgba(255, 183, 77, 0.5);
}

.status-paid { 
  background: rgba(144, 202, 249, 0.15); 
  border: 1px solid rgba(144, 202, 249, 0.4); 
  color: #90CAF9; 
}
.status-paid .status-dot { 
  background: #90CAF9;
  box-shadow: 0 0 8px rgba(144, 202, 249, 0.5);
}

.status-ticketed { 
  background: rgba(129, 199, 132, 0.15); 
  border: 1px solid rgba(129, 199, 132, 0.4); 
  color: #81C784; 
}
.status-ticketed .status-dot { 
  background: #81C784;
  box-shadow: 0 0 8px rgba(129, 199, 132, 0.5);
}

.status-completed { 
  background: rgba(129, 199, 132, 0.15); 
  border: 1px solid rgba(129, 199, 132, 0.4); 
  color: #81C784; 
}
.status-completed .status-dot { 
  background: #81C784;
  box-shadow: 0 0 8px rgba(129, 199, 132, 0.5);
}

.status-cancelled { 
  background: rgba(158, 158, 158, 0.15); 
  border: 1px solid rgba(158, 158, 158, 0.4); 
  color: #9e9e9e; 
}
.status-cancelled .status-dot { 
  background: #9e9e9e;
  animation: none;
}

.order-time { 
  color: #777; 
  font-size: 0.8rem; 
  margin-top: 6px;
  font-weight: 500;
}

/* ===== 时间轴 ===== */
.order-timeline { 
  display: flex; 
  gap: 0; 
  padding: 16px 0 12px;
}

.tl-node {
  flex: 1; 
  display: flex; 
  flex-direction: column; 
  align-items: center;
  position: relative; 
  text-align: center;
}

.tl-node::before {
  content: ''; 
  position: absolute; 
  top: 16px; 
  left: 0; 
  right: 50%;
  height: 3px; 
  background: #333;
  border-radius: 2px;
}

.tl-node::after {
  content: ''; 
  position: absolute; 
  top: 16px; 
  left: 50%; 
  right: 0;
  height: 3px; 
  background: #333;
  border-radius: 2px;
}

.tl-node.first::before { display: none; }

.tl-node.active::before,
.tl-node.active::after {
  background: linear-gradient(90deg, #81C784 0%, #A5D6A7 100%);
}

.tl-icon {
  width: 36px; 
  height: 36px; 
  border-radius: 50%;
  background: #252525; 
  border: 3px solid #3a3a3a;
  display: flex; 
  align-items: center; 
  justify-content: center;
  z-index: 1; 
  margin-bottom: 10px; 
  transition: all 0.4s cubic-bezier(0.4, 0, 0.2, 1);
}

.tl-icon-inner { 
  font-size: 0.85rem; 
  color: #666;
  font-weight: 800;
}

.tl-node.active .tl-icon {
  background: linear-gradient(135deg, #81C784 0%, #66BB6A 100%);
  border-color: #81C784;
  box-shadow: 0 4px 16px rgba(129, 199, 132, 0.4);
}

.tl-node.active .tl-icon-inner {
  color: #ffffff;
}

.tl-content { 
  display: flex; 
  flex-direction: column; 
}

.tl-label { 
  font-size: 0.85rem; 
  color: #888; 
  margin-bottom: 4px;
  font-weight: 600;
  transition: color 0.3s;
}
.tl-time { 
  font-size: 0.75rem; 
  color: #666;
  font-weight: 500;
}

.tl-node.active .tl-label { 
  color: #81C784; 
  font-weight: 700;
}
.tl-node.active .tl-time { 
  color: #e0e0e0;
}

/* ===== 操作按钮 ===== */
.order-actions { 
  margin-top: 18px; 
  display: flex; 
  gap: 12px; 
  justify-content: flex-end;
  padding-top: 12px;
  border-top: 1px solid #252525;
}

.empty-state {
  padding: 100px 20px;
}

.empty-state .icon {
  font-size: 5rem;
  margin-bottom: 20px;
  opacity: 0.6;
}

.empty-state h3 {
  font-size: 1.3rem;
  margin-bottom: 16px;
  color: #e0e0e0;
}

@media (max-width: 768px) {
  .orders-page {
    padding: 24px 16px;
  }
  
  .page-title {
    font-size: 24px;
  }
  
  .order-top { 
    flex-direction: column; 
    gap: 12px; 
  }
  
  .order-status-area { 
    text-align: left; 
  }
  
  .order-timeline { 
    flex-wrap: wrap; 
    gap: 16px; 
  }
  
  .tl-node::before, .tl-node::after { display: none; }
  
  .tl-node { 
    flex: 0 0 auto; 
    flex-direction: row; 
    gap: 12px;
    align-items: center;
  }
  
  .tl-icon {
    margin-bottom: 0;
  }
  
  .tl-content {
    align-items: flex-start;
  }
}
</style>
