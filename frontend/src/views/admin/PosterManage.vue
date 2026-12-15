<template>
  <div class="poster-page">
    <div class="page-head">
      <div>
        <h3>🖼️ 海报管理</h3>
        <p>
          共 {{ summary.all }} 部影片 · 缺海报
          <button class="link-btn" @click="onlyMissing">{{ summary.missing }} 张</button>
        </p>
      </div>
      <n-space :size="8">
        <n-button size="small" quaternary :loading="loading" @click="load">
          <template #icon><n-icon><RefreshOutline /></n-icon></template>
          刷新
        </n-button>
        <n-button size="small" type="primary" @click="openQuickUpload">
          <template #icon><n-icon><CloudUploadOutline /></n-icon></template>
          上传新海报
        </n-button>
      </n-space>
    </div>

    <div class="toolbar">
      <n-input
        v-model:value="filters.keyword"
        class="search"
        placeholder="搜索片名或导演..."
        clearable
        @keyup.enter="reloadNow"
        @clear="reloadNow"
      >
        <template #prefix><n-icon><SearchOutline /></n-icon></template>
      </n-input>
      <n-select v-model:value="filters.poster" :options="posterOptions" style="width:126px" @update:value="reloadNow" />
      <n-select v-model:value="filters.run" :options="runOptions" style="width:126px" @update:value="reloadNow" />
      <n-select v-model:value="filters.sort" :options="sortOptions" style="width:136px" @update:value="reloadNow" />
      <span class="toolbar-tip">共 {{ pagination.itemCount }} 条结果</span>
    </div>

    <n-spin :show="loading">
      <div v-if="movies.length" class="poster-grid">
        <div v-for="m in movies" :key="m.id" class="poster-card">
          <div class="poster-img-wrap">
            <img
              v-if="m.posterPath && !m._broken"
              :src="posterUrl(m.posterPath)"
              :alt="m.title"
              @error="m._broken = true"
            />
            <div v-else class="no-poster">
              <span class="no-icon">🎬</span>
              <em>{{ m._broken ? '图片加载失败' : '缺海报' }}</em>
            </div>
            <span class="poster-badge" :class="badgeClass(m)">{{ badgeText(m) }}</span>
            <div class="poster-overlay">
              <n-button size="tiny" type="warning" @click.stop="openReplace(m)">替换</n-button>
              <n-button size="tiny" @click.stop="editMovie(m)">编辑</n-button>
              <n-dropdown :options="cardMenu" trigger="click" @select="(key) => onCardMenu(key, m)">
                <n-button size="tiny" quaternary circle @click.stop>
                  <template #icon><n-icon><EllipsisHorizontalOutline /></n-icon></template>
                </n-button>
              </n-dropdown>
            </div>
          </div>
          <div class="card-footer">
            <h5 :title="m.title">{{ m.title }}</h5>
            <div class="sub">
              <span>{{ m.releaseDate || '未定档' }}</span>
              <span>{{ runLabel(m.runStatus) }}</span>
            </div>
          </div>
        </div>
      </div>

      <n-empty v-else-if="!loading" class="empty" description="没有符合条件的影片">
        <template #extra>
          <n-button size="small" @click="clearFilters">清除筛选</n-button>
        </template>
      </n-empty>
    </n-spin>

    <div v-if="pagination.itemCount" class="pager">
      <n-pagination
        v-model:page="pagination.page"
        v-model:page-size="pagination.pageSize"
        :item-count="pagination.itemCount"
        :page-sizes="[24, 48, 96]"
        show-size-picker
        show-quick-jumper
        @update:page="load"
        @update:page-size="onSizeChange"
      />
    </div>

    <!-- 快速上传：远程搜索影片，不再一次性拉 231 个选项 -->
    <n-modal v-model:show="quickVisible" preset="card" title="上传新海报" style="width:460px">
      <n-form label-placement="top" :show-require-mark="false">
        <n-form-item label="选择影片">
          <n-select
            v-model:value="quick.movieId"
            filterable
            remote
            clearable
            :options="quickOptions"
            :loading="quickLoading"
            placeholder="输入片名搜索，例如：流浪地球"
            @search="searchQuick"
          />
        </n-form-item>
        <n-form-item label="海报文件">
          <n-upload :max="1" accept="image/*" @change="handleQuickFile">
            <n-button>选择文件</n-button>
          </n-upload>
        </n-form-item>
      </n-form>
      <template #footer>
        <n-space justify="end">
          <n-button @click="quickVisible = false">取消</n-button>
          <n-button type="primary" :loading="quickUploading" :disabled="!quick.movieId || !quickFile" @click="doQuickUpload">
            上传
          </n-button>
        </n-space>
      </template>
    </n-modal>

    <!-- 卡片替换 -->
    <n-modal v-model:show="replaceVisible" preset="card" title="替换海报" style="width:450px">
      <p class="replace-title">当前影片：<strong>{{ replaceMovie?.title }}</strong></p>
      <n-upload :max="1" accept="image/*" @change="handleReplaceFile">
        <n-button type="info">选择新海报</n-button>
      </n-upload>
      <template #footer>
        <n-space justify="end">
          <n-button @click="replaceVisible = false">取消</n-button>
          <n-button type="warning" :loading="replacing" :disabled="!replaceFile" @click="doReplace">
            确认替换
          </n-button>
        </n-space>
      </template>
    </n-modal>
  </div>
</template>

<script setup>
import { reactive, ref, onMounted, onBeforeUnmount, watch, nextTick } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { createDiscreteApi } from 'naive-ui'
import {
  SearchOutline, RefreshOutline, CloudUploadOutline, EllipsisHorizontalOutline,
} from '@vicons/ionicons5'
import api from '@/utils/api'
import { posterUrl } from '@/utils/poster'

const { message, dialog } = createDiscreteApi(['message', 'dialog'])
const route = useRoute()
const router = useRouter()

const movies = ref([])
const loading = ref(false)
const summary = reactive({ all: 0, missing: 0 })
const filters = reactive({ keyword: '', poster: 'all', run: 'all', sort: 'update' })
const pagination = reactive({ page: 1, pageSize: 24, itemCount: 0 })

const posterOptions = [
  { label: '全部海报', value: 'all' },
  { label: '有海报', value: 'exists' },
  { label: '缺海报', value: 'missing' },
]
const runOptions = [
  { label: '全部档期', value: 'all' },
  { label: '正在热映', value: 'showing' },
  { label: '即将上映', value: 'upcoming' },
  { label: '已下映', value: 'offline' },
]
const sortOptions = [
  { label: '最近更新', value: 'update' },
  { label: '片名 A-Z', value: 'title' },
  { label: '上映日期', value: 'release' },
]
const cardMenu = [
  { label: '查看影片详情', key: 'view' },
  { label: '删除海报', key: 'delete' },
]

const quickVisible = ref(false)
const quick = reactive({ movieId: null })
const quickOptions = ref([])
const quickLoading = ref(false)
const quickFile = ref(null)
const quickUploading = ref(false)

const replaceVisible = ref(false)
const replaceMovie = ref(null)
const replaceFile = ref(null)
const replacing = ref(false)

let searchTimer = null
let quickTimer = null

async function load() {
  loading.value = true
  try {
    const res = await api.get('/posters/page', {
      params: {
        page: pagination.page,
        size: pagination.pageSize,
        keyword: filters.keyword || undefined,
        posterStatus: filters.poster,
        runStatus: filters.run,
        sort: filters.sort,
      },
    })
    const data = res.data || {}
    movies.value = (data.records || []).map((movie) => ({ ...movie, _broken: false }))
    pagination.itemCount = data.total || 0
    pagination.page = data.current || 1
    pagination.pageSize = data.size || pagination.pageSize
    summary.all = data.all || 0
    summary.missing = data.missing || 0

    if (!movies.value.length && pagination.page > 1) {
      pagination.page = 1
      await load()
    }
  } finally {
    loading.value = false
  }
}

function reloadNow() {
  if (searchTimer) clearTimeout(searchTimer)
  pagination.page = 1
  load()
}

function onSizeChange(size) {
  pagination.pageSize = size
  pagination.page = 1
  load()
}

function onlyMissing() {
  filters.poster = filters.poster === 'missing' ? 'all' : 'missing'
  reloadNow()
}

function clearFilters() {
  filters.keyword = ''
  filters.poster = 'all'
  filters.run = 'all'
  filters.sort = 'update'
  reloadNow()
}

function badgeText(movie) {
  if (!movie.posterPath) return '缺海报'
  if (movie._broken) return '加载失败'
  return '已上传'
}

function badgeClass(movie) {
  if (!movie.posterPath) return 'badge-missing'
  if (movie._broken) return 'badge-broken'
  return 'badge-ok'
}

function runLabel(status) {
  const map = { SHOWING: '热映', ENDING: '即将下映', UPCOMING: '待映', OFFLINE: '已下映' }
  return map[status] || '—'
}

function editMovie(movie) {
  // 带上当前完整地址，编辑页保存/返回时能回到同样的搜索与页码
  router.push({
    path: `/admin/movies/edit/${movie.id}`,
    query: { from: 'posters', back: router.currentRoute.value.fullPath },
  })
}

function viewMovie(movie) {
  window.open(`/detail/${movie.id}`, '_blank', 'noopener')
}

function onCardMenu(key, movie) {
  if (key === 'view') viewMovie(movie)
  else if (key === 'delete') delPoster(movie)
}

function openReplace(movie) {
  replaceMovie.value = movie
  replaceFile.value = null
  replaceVisible.value = true
}

function handleReplaceFile({ file }) {
  replaceFile.value = file.file
}

async function doReplace() {
  if (!replaceFile.value) return
  replacing.value = true
  const fd = new FormData()
  fd.append('poster', replaceFile.value)
  try {
    await api.put(`/posters/${replaceMovie.value.id}`, fd)
    message.success('替换成功')
    replaceVisible.value = false
    await load()
  } catch { /* 拦截器已提示 */ }
  replacing.value = false
}

async function delPoster(movie) {
  dialog.warning({
    title: '删除海报',
    content: `确定删除《${movie.title}》的海报吗？影片信息不会受影响。`,
    positiveText: '删除',
    negativeText: '取消',
    onPositiveClick: async () => {
      try {
        await api.delete(`/posters/${movie.id}`)
        message.success('已删除')
        await load()
      } catch { /* 拦截器已提示 */ }
    },
  })
}

function openQuickUpload() {
  quick.movieId = null
  quickFile.value = null
  quickVisible.value = true
  searchQuick('')
}

function searchQuick(keyword) {
  if (quickTimer) clearTimeout(quickTimer)
  quickTimer = setTimeout(async () => {
    quickLoading.value = true
    try {
      const res = await api.get('/movies', {
        params: { page: 1, size: 20, keyword: keyword || undefined },
      })
      quickOptions.value = (res.data?.records || []).map((m) => ({
        label: `${m.title}${m.posterPath ? '（已有海报）' : '（缺海报）'}`,
        value: m.id,
      }))
    } finally {
      quickLoading.value = false
    }
  }, 260)
}

function handleQuickFile({ file }) {
  quickFile.value = file.file
}

async function doQuickUpload() {
  if (!quick.movieId || !quickFile.value) return
  quickUploading.value = true
  const fd = new FormData()
  fd.append('movieId', quick.movieId)
  fd.append('poster', quickFile.value)
  try {
    await api.post('/posters/upload', fd)
    message.success('上传成功')
    quickVisible.value = false
    await load()
  } catch { /* 拦截器已提示 */ }
  quickUploading.value = false
}

// 把筛选同步到地址栏，编辑/刷新回来都能还原
function syncQuery() {
  const query = {}
  if (filters.keyword) query.q = filters.keyword
  if (filters.poster !== 'all') query.poster = filters.poster
  if (filters.run !== 'all') query.run = filters.run
  if (filters.sort !== 'update') query.sort = filters.sort
  if (pagination.page > 1) query.page = String(pagination.page)
  router.replace({ path: '/admin/posters', query })
}

watch(
  [() => filters.keyword, () => filters.poster, () => filters.run, () => filters.sort, () => pagination.page],
  syncQuery,
)

let restoring = true
watch(() => filters.keyword, () => {
  if (restoring) return
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    pagination.page = 1
    load()
  }, 350)
})

onMounted(() => {
  const q = route.query
  if (q.q) filters.keyword = String(q.q)
  if (q.poster) filters.poster = String(q.poster)
  if (q.run) filters.run = String(q.run)
  if (q.sort) filters.sort = String(q.sort)
  if (q.page) pagination.page = Math.max(1, Number(q.page) || 1)
  load()
  nextTick(() => { restoring = false })
})
onBeforeUnmount(() => {
  if (searchTimer) clearTimeout(searchTimer)
  if (quickTimer) clearTimeout(quickTimer)
})
</script>

<style scoped>
.poster-page {
  padding: 4px 2px 24px;
  position: relative;
  z-index: 2;
}

.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 20px;
  margin-bottom: 16px;
}

.page-head h3 {
  margin: 0 0 6px;
  font-size: 1.15rem;
  color: var(--color-text);
}

.page-head p {
  margin: 0;
  color: #8f8f8f;
  font-size: 0.78rem;
}

.link-btn {
  border: 0;
  background: transparent;
  color: #e6a23c;
  cursor: pointer;
  padding: 0;
  font-size: inherit;
  text-decoration: underline;
}

.toolbar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 16px;
}

.search {
  width: 300px;
  max-width: 100%;
}

.toolbar-tip {
  margin-left: auto;
  color: #7d7d7d;
  font-size: 0.72rem;
}

.poster-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(158px, 1fr));
  gap: 14px;
}

.poster-card {
  background: #1a1a1a;
  border: 1px solid #2d2d2d;
  border-radius: 10px;
  overflow: hidden;
  transition: transform 0.2s, box-shadow 0.2s;
}

.poster-card:hover {
  transform: translateY(-3px);
  box-shadow: 0 8px 24px rgba(229, 9, 20, 0.12);
}

.poster-img-wrap {
  position: relative;
  width: 100%;
  aspect-ratio: 2 / 3;
  overflow: hidden;
  background: #232323;
}

.poster-img-wrap img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.no-poster {
  width: 100%;
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  color: #9a9a9a;
}

.no-icon {
  font-size: 1.6rem;
  opacity: 0.6;
}

.no-poster em {
  font-style: normal;
  font-size: 0.72rem;
}

.poster-badge {
  position: absolute;
  top: 8px;
  left: 8px;
  padding: 2px 7px;
  border-radius: 999px;
  font-size: 0.66rem;
  line-height: 1.5;
  border: 1px solid transparent;
  backdrop-filter: blur(4px);
}

.badge-ok {
  color: #8bd46e;
  background: rgba(103, 194, 58, 0.16);
  border-color: rgba(103, 194, 58, 0.28);
}

.badge-missing {
  color: #e6a23c;
  background: rgba(230, 162, 60, 0.16);
  border-color: rgba(230, 162, 60, 0.28);
}

.badge-broken {
  color: #ff7b7b;
  background: rgba(229, 9, 20, 0.16);
  border-color: rgba(229, 9, 20, 0.28);
}

.poster-overlay {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  padding: 10px 8px 8px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  background: linear-gradient(to top, rgba(0, 0, 0, 0.86), transparent);
  opacity: 0;
  transition: opacity 0.2s;
}

.poster-card:hover .poster-overlay {
  opacity: 1;
}

.card-footer {
  padding: 9px 10px 10px;
}

.card-footer h5 {
  margin: 0;
  color: #f2f2f2;
  font-size: 0.86rem;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.card-footer .sub {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  margin-top: 4px;
  color: #858585;
  font-size: 0.68rem;
}

.pager {
  display: flex;
  justify-content: flex-end;
  margin-top: 18px;
}

.empty {
  padding: 60px 20px;
}

.replace-title {
  margin: 0 0 12px;
  color: #c9c9c9;
  font-size: 0.85rem;
}

@media (max-width: 720px) {
  .search {
    width: 100%;
  }

  .toolbar-tip {
    display: none;
  }

  .poster-grid {
    grid-template-columns: repeat(auto-fill, minmax(138px, 1fr));
  }
}
</style>
