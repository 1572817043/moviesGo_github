<template>
  <div class="family-page">
    <header class="family-hero">
      <h1>👨‍👩‍👧 亲子场</h1>
      <p>日间动画与家庭片专场，1.3–1.5 米儿童可购五折儿童票，一人一座</p>
      <div class="family-tags">
        <span>09:00–20:00</span>
        <span>动画 / 家庭</span>
        <span>儿童票 5 折</span>
      </div>
    </header>

    <div v-if="loading" class="family-loading">加载亲子场次…</div>

    <div v-else-if="list.length" class="family-list">
      <n-card v-for="m in list" :key="m.movieId" class="family-card" :bordered="false">
        <div class="fc-head">
          <img :src="getMoviePoster(m.title, m.poster)" class="fc-poster" :alt="m.title" />
          <div class="fc-info">
            <h3>{{ m.title }}</h3>
            <p class="fc-meta">{{ m.genre }} · {{ m.duration }} 分钟</p>
            <p class="fc-note">
              儿童票 <b>¥{{ childPriceOf(m) }}</b>（成人票 5 折） · 共 {{ m.screenings.length }} 场
            </p>
          </div>
          <router-link :to="`/detail/${m.movieId}`" class="fc-detail">影片详情 →</router-link>
        </div>

        <div class="fc-shows">
          <button
            v-for="s in m.screenings"
            :key="s.screeningId"
            class="show-chip"
            @click="goSeat(s.screeningId)"
          >
            <b>{{ s.date.slice(5) }} {{ s.weekday }}</b>
            <span>{{ s.time }} · {{ s.hall }}</span>
            <em>¥{{ s.price }} · 余 {{ s.remaining }}</em>
          </button>
        </div>
      </n-card>
    </div>

    <div v-else class="family-empty">
      <div class="icon">🎈</div>
      <h3>近两周暂无亲子场</h3>
      <p>亲子场为 09:00–20:00 的动画/家庭片场次，过几天再来看看</p>
      <n-button type="error" @click="$router.push('/movies')">去看全部影片</n-button>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import api from '@/utils/api'
import { getMoviePoster } from '@/utils/poster'

const router = useRouter()
const list = ref([])
const loading = ref(true)

function childPriceOf(movie) {
  const price = Number(movie.screenings?.[0]?.price || 0)
  return (price * 0.5).toFixed(2)
}

function goSeat(screeningId) {
  router.push(`/seat/${screeningId}`)
}

async function load() {
  loading.value = true
  try {
    const res = await api.get('/family/showings', { params: { days: 14 } })
    list.value = res.data || []
  } catch { /* handled */ }
  loading.value = false
}

onMounted(load)
</script>

<style scoped>
.family-page {
  max-width: 1180px;
  margin: 0 auto;
  padding: 96px 24px 60px;
  min-height: 70vh;
}

.family-hero {
  margin-bottom: 26px;
}

.family-hero h1 {
  margin: 0;
  font-size: 1.9rem;
  letter-spacing: 1px;
}

.family-hero p {
  margin: 8px 0 0;
  color: #a8a8a8;
  font-size: 0.9rem;
}

.family-tags {
  display: flex;
  gap: 8px;
  margin-top: 14px;
}

.family-tags span {
  padding: 3px 10px;
  border-radius: 12px;
  font-size: 0.72rem;
  color: #ffb74d;
  background: rgba(255, 159, 28, 0.1);
  border: 1px solid rgba(255, 159, 28, 0.3);
}

.family-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.family-card {
  background: #171717;
  border: 1px solid rgba(255, 255, 255, 0.06);
}

.fc-head {
  display: flex;
  align-items: center;
  gap: 16px;
}

.fc-poster {
  width: 64px;
  height: 92px;
  object-fit: cover;
  border-radius: 6px;
  flex-shrink: 0;
}

.fc-info {
  flex: 1;
  min-width: 0;
}

.fc-info h3 {
  margin: 0;
  font-size: 1.05rem;
  color: #f0f0f0;
}

.fc-meta {
  margin: 5px 0 0;
  font-size: 0.78rem;
  color: #8f8f8f;
}

.fc-note {
  margin: 7px 0 0;
  font-size: 0.78rem;
  color: #a8a8a8;
}

.fc-note b {
  color: #ff8a80;
}

.fc-detail {
  font-size: 0.78rem;
  color: #8f8f8f;
  text-decoration: none;
  flex-shrink: 0;
}

.fc-detail:hover {
  color: #fff;
}

.fc-shows {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 14px;
  padding-top: 14px;
  border-top: 1px dashed rgba(255, 255, 255, 0.08);
}

.show-chip {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  gap: 2px;
  padding: 8px 12px;
  border-radius: 8px;
  border: 1px solid rgba(255, 255, 255, 0.1);
  background: rgba(255, 255, 255, 0.03);
  cursor: pointer;
  transition: all 0.2s;
}

.show-chip:hover {
  border-color: rgba(229, 9, 20, 0.6);
  background: rgba(229, 9, 20, 0.08);
}

.show-chip b {
  font-size: 0.76rem;
  color: #ffb74d;
}

.show-chip span {
  font-size: 0.78rem;
  color: #e0e0e0;
}

.show-chip em {
  font-style: normal;
  font-size: 0.7rem;
  color: #8f8f8f;
}

.family-loading {
  padding: 60px;
  text-align: center;
  color: #8f8f8f;
}

.family-empty {
  padding: 70px 20px;
  text-align: center;
  color: #9a9a9a;
}

.family-empty .icon {
  font-size: 2rem;
}

.family-empty h3 {
  color: #e0e0e0;
  margin: 10px 0 6px;
}

.family-empty p {
  font-size: 0.82rem;
  margin-bottom: 18px;
}
</style>
