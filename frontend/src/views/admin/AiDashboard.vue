<template>
  <div class="ops-page">
    <div class="page-head">
      <h3>📊 AI 运营看板</h3>
    </div>

    <div class="stat-grid">
      <div class="stat-card">
        <span class="stat-label">今日提问</span>
        <b class="stat-value">{{ data.todayChats }}</b>
        <em>近 7 天 {{ data.weekChats }} 次</em>
      </div>
      <div class="stat-card">
        <span class="stat-label">今日 token</span>
        <b class="stat-value">{{ data.todayTokens }}</b>
        <em>近 7 天 {{ data.weekTokens }}</em>
      </div>
      <div class="stat-card">
        <span class="stat-label">平均工具步骤</span>
        <b class="stat-value">{{ data.avgSteps }}</b>
        <em>每次会话（近 7 天）</em>
      </div>
      <div class="stat-card">
        <span class="stat-label">今日拦截</span>
        <b class="stat-value warn">{{ data.todayBlocks }}</b>
        <em>待处理举报 {{ data.pendingReports }} 条</em>
      </div>
    </div>

    <n-card class="chart-card" title="近 7 天对话量" :bordered="false">
      <div v-if="data.trend && data.trend.length" class="bars">
        <div v-for="d in data.trend" :key="d.day" class="bar-item">
          <span class="bar-val">{{ d.chats }}</span>
          <div class="bar-wrap">
            <div class="bar" :style="{ height: barHeight(d.chats) }"></div>
          </div>
          <span class="bar-day">{{ d.day }}</span>
          <span class="bar-token">{{ d.tokens }} tk</span>
        </div>
      </div>
      <div v-else class="empty">近 7 天还没有对话记录</div>
    </n-card>

    <n-card class="chart-card" title="工具调用分布（近 7 天）" :bordered="false">
      <div v-if="data.tools && data.tools.length" class="tool-list">
        <div v-for="t in data.tools" :key="t.tool" class="tool-row">
          <span class="tool-name">{{ toolLabel(t.tool) }}</span>
          <div class="tool-track"><i :style="{ width: toolWidth(t.count) }"></i></div>
          <span class="tool-count">{{ t.count }}</span>
        </div>
      </div>
      <div v-else class="empty">还没有工具调用记录</div>
    </n-card>
  </div>
</template>

<script setup>
import { ref, onMounted, computed } from 'vue'
import api from '@/utils/api'

const data = ref({
  todayChats: 0,
  todayTokens: 0,
  weekChats: 0,
  weekTokens: 0,
  todayBlocks: 0,
  pendingReports: 0,
  avgSteps: 0,
  trend: [],
  tools: [],
})

const maxChats = computed(() => Math.max(1, ...(data.value.trend || []).map((d) => Number(d.chats) || 0)))
const maxTools = computed(() => Math.max(1, ...(data.value.tools || []).map((d) => Number(d.count) || 0)))

function barHeight(value) {
  const ratio = (Number(value) || 0) / maxChats.value
  return Math.max(4, Math.round(ratio * 120)) + 'px'
}

function toolWidth(value) {
  const ratio = (Number(value) || 0) / maxTools.value
  return Math.max(3, Math.round(ratio * 100)) + '%'
}

const TOOL_LABELS = {
  search_movies: '检索影片',
  list_screenings: '查询场次',
  get_seat_status: '查询座位',
  get_movie_reviews: '查询口碑',
  draft_order: '生成草稿',
  get_recommendations: '个性化推荐',
  get_my_orders: '我的订单',
  search_policy: '规则条款',
}

function toolLabel(tool) {
  return TOOL_LABELS[tool] || tool
}

async function load() {
  try {
    const res = await api.get('/ai/admin/ops/overview')
    data.value = { ...data.value, ...(res.data || {}) }
  } catch { /* handled */ }
}

onMounted(load)
</script>

<style scoped>
.ops-page {
  padding: 4px;
}

.page-head h3 {
  margin: 0;
  font-size: 1.15rem;
  letter-spacing: 0.5px;
}

.page-head p {
  margin: 6px 0 18px;
  color: #8b8b8b;
  font-size: 0.78rem;
}

.stat-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 14px;
  margin-bottom: 16px;
}

@media (max-width: 1100px) {
  .stat-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

.stat-card {
  background: rgba(255, 255, 255, 0.03);
  border: 1px solid rgba(255, 255, 255, 0.07);
  border-radius: 10px;
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.stat-label {
  font-size: 0.76rem;
  color: #9a9a9a;
}

.stat-value {
  font-size: 1.7rem;
  color: #fff;
  font-weight: 700;
}

.stat-value.warn {
  color: #ff8a80;
}

.stat-card em {
  font-style: normal;
  font-size: 0.7rem;
  color: #6f6f6f;
}

.chart-card {
  margin-bottom: 14px;
  background: rgba(255, 255, 255, 0.02);
}

.bars {
  display: flex;
  align-items: flex-end;
  gap: 22px;
  padding: 8px 6px 0;
  min-height: 180px;
}

.bar-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  flex: 1;
}

.bar-wrap {
  height: 120px;
  display: flex;
  align-items: flex-end;
}

.bar {
  width: 26px;
  border-radius: 5px 5px 0 0;
  background: linear-gradient(180deg, #ff5a5f, #b30b12);
  transition: height 0.3s;
}

.bar-val {
  font-size: 0.75rem;
  color: #e8e8e8;
}

.bar-day {
  font-size: 0.72rem;
  color: #9a9a9a;
}

.bar-token {
  font-size: 0.66rem;
  color: #6f6f6f;
}

.tool-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.tool-row {
  display: grid;
  grid-template-columns: 110px 1fr 50px;
  align-items: center;
  gap: 12px;
}

.tool-name {
  font-size: 0.8rem;
  color: #c9c9c9;
}

.tool-track {
  height: 8px;
  border-radius: 4px;
  background: rgba(255, 255, 255, 0.06);
  overflow: hidden;
}

.tool-track i {
  display: block;
  height: 100%;
  border-radius: 4px;
  background: linear-gradient(90deg, #b30b12, #ff5a5f);
}

.tool-count {
  font-size: 0.78rem;
  color: #ffb74d;
  text-align: right;
}

.empty {
  padding: 24px;
  text-align: center;
  color: #7a7a7a;
  font-size: 0.82rem;
}
</style>
