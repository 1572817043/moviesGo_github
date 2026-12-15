<template>
  <div class="forum-new">
    <header class="new-head">
      <button class="back" type="button" @click="$router.back()">← 返回</button>
      <h1>发帖</h1>
    </header>

    <n-input
      v-model:value="title"
      class="title-input"
      placeholder="标题"
      maxlength="60"
      show-count
      :bordered="false"
    />

    <n-input
      v-model:value="content"
      type="textarea"
      class="content-input"
      placeholder="聊聊这部电影…"
      maxlength="2000"
      show-count
      :autosize="{ minRows: 8, maxRows: 18 }"
      :bordered="false"
    />

    <div class="image-grid">
      <div v-for="(img, index) in images" :key="img.key" class="image-item">
        <img :src="img.url" alt="" />
        <button type="button" class="image-remove" @click="removeImage(index)">✕</button>
      </div>
      <button
        v-if="images.length < 9"
        type="button"
        class="image-add"
        :disabled="uploading"
        @click="pickFiles"
      >
        <span v-if="uploading">上传中…</span>
        <template v-else>
          <span class="plus">＋</span>
          <span>{{ images.length }}/9</span>
        </template>
      </button>
    </div>
    <input ref="fileRef" type="file" accept="image/jpeg,image/png,image/webp,image/gif" multiple hidden @change="onFiles" />

    <div class="movie-row">
      <n-select
        v-model:value="movieId"
        class="movie-select"
        filterable
        remote
        clearable
        placeholder="关联影片（可选）"
        :options="movieOptions"
        :loading="movieLoading"
        @search="searchMovies"
      />
      <n-button type="error" size="large" :loading="submitting" :disabled="!canSubmit" @click="submit">
        发布
      </n-button>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import api from '@/utils/api'

const router = useRouter()
const route = useRoute()

const title = ref('')
const content = ref('')
const images = ref([])
const movieId = ref(null)
const movieOptions = ref([])
const movieLoading = ref(false)
const uploading = ref(false)
const submitting = ref(false)
const fileRef = ref(null)
let searchTimer = null

const canSubmit = computed(() => title.value.trim().length >= 2
  && content.value.trim().length > 0
  && !uploading.value
  && !submitting.value)

onMounted(async () => {
  await loadMovies('')
  const preset = Number(route.query.movieId)
  if (preset) {
    try {
      const res = await api.get(`/movies/${preset}`)
      movieId.value = preset
      if (!movieOptions.value.some((item) => item.value === preset)) {
        movieOptions.value.unshift({ label: res.data.title, value: preset })
      }
    } catch (e) {
      // 影片不存在时保持“未关联”
    }
  }
})

async function loadMovies(keyword) {
  movieLoading.value = true
  try {
    const res = await api.get('/movies', { params: { page: 1, size: 20, keyword: keyword || undefined } })
    const records = res.data?.records || []
    movieOptions.value = records.map((m) => ({ label: m.title, value: m.id }))
  } catch (e) {
    movieOptions.value = []
  } finally {
    movieLoading.value = false
  }
}

function searchMovies(keyword) {
  clearTimeout(searchTimer)
  searchTimer = setTimeout(() => loadMovies(keyword), 300)
}

function pickFiles() {
  fileRef.value?.click()
}

async function onFiles(event) {
  const files = Array.from(event.target.files || [])
  event.target.value = ''
  if (!files.length) return
  uploading.value = true
  try {
    for (const file of files) {
      if (images.value.length >= 9) break
      if (!file.type.startsWith('image/')) {
        window.alert('只支持图片文件')
        continue
      }
      if (file.size > 5 * 1024 * 1024) {
        window.alert(`${file.name} 超过 5MB`)
        continue
      }
      const form = new FormData()
      form.append('file', file)
      const res = await api.post('/forum/upload', form, { timeout: 60000 })
      images.value.push(res.data)
    }
  } catch (e) {
    // 拦截器已提示
  } finally {
    uploading.value = false
  }
}

function removeImage(index) {
  images.value.splice(index, 1)
}

async function submit() {
  if (!canSubmit.value) return
  submitting.value = true
  try {
    const res = await api.post('/forum/posts', {
      title: title.value.trim(),
      content: content.value.trim(),
      images: images.value.map((img) => img.key),
      movieId: movieId.value,
    })
    router.replace(`/forum/${res.data.id}`)
  } catch (e) {
    // 拦截器已提示
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.forum-new {
  max-width: 760px;
  margin: 0 auto;
  padding: 26px 24px 60px;
  color: var(--color-text);
}
.new-head {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 16px;
}
.new-head h1 {
  margin: 0;
  font-size: 1.3rem;
}
.back {
  border: none;
  background: transparent;
  color: var(--color-text-muted);
  cursor: pointer;
  font-size: 0.84rem;
  padding: 0;
}
.title-input :deep(.n-input__border),
.content-input :deep(.n-input__border) {
  display: none;
}
.title-input {
  background: var(--color-bg-card);
  border: 1px solid var(--color-border);
  border-radius: 12px;
  padding: 6px 4px;
}
.title-input :deep(.n-input__input-el) {
  font-size: 1.15rem;
  font-weight: 600;
}
.content-input {
  margin-top: 12px;
  background: var(--color-bg-card);
  border: 1px solid var(--color-border);
  border-radius: 12px;
  padding: 8px 4px;
}
.content-input :deep(.n-input__textarea-el) {
  font-size: 0.95rem;
  line-height: 1.8;
}
.image-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(104px, 1fr));
  gap: 10px;
  margin-top: 14px;
}
.image-item {
  position: relative;
  aspect-ratio: 1;
  border-radius: 10px;
  overflow: hidden;
  border: 1px solid var(--color-border);
}
.image-item img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}
.image-remove {
  position: absolute;
  top: 4px;
  right: 4px;
  width: 22px;
  height: 22px;
  border-radius: 50%;
  border: none;
  background: rgba(0, 0, 0, 0.6);
  color: #fff;
  cursor: pointer;
  line-height: 1;
}
.image-add {
  aspect-ratio: 1;
  border: 1px dashed var(--color-border);
  background: transparent;
  color: var(--color-text-muted);
  border-radius: 10px;
  cursor: pointer;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4px;
  font-size: 0.76rem;
}
.image-add:hover {
  border-color: rgba(229, 9, 20, 0.5);
}
.plus {
  font-size: 1.4rem;
  line-height: 1;
}
.movie-row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 20px;
}
.movie-select {
  flex: 1;
}
@media (max-width: 640px) {
  .forum-new {
    padding: 20px 14px 40px;
  }
  .image-grid {
    grid-template-columns: repeat(3, 1fr);
  }
}
</style>
