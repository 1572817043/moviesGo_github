<template>
  <div class="ai-config">
    <header class="page-head">
      <div>
        <h2>AI 模型配置</h2>
      </div>
      <n-button type="primary" @click="openCreate(null)">
        <template #icon><n-icon><AddOutline /></n-icon></template>
        新增配置
      </n-button>
    </header>

    <n-alert
      v-if="status"
      :type="status.active ? (status.fallbackActive ? 'warning' : 'success') : 'error'"
      :bordered="false"
      class="status-line"
      :show-icon="true"
    >
      <template v-if="status.active">
        当前使用 <b>{{ status.active.name }}</b>
        <template v-if="status.fallbackActive">（主厂商异常，已切备用）</template>
        · 今日调用 {{ status.todayCalls }} 次 · 兜底 {{ status.fallbackToday }} 次
      </template>
      <template v-else>当前没有可用模型，请求会走规则兜底或手动流程</template>
    </n-alert>

    <section class="presets">
      <n-card
        v-for="p in presets"
        :key="p.key"
        size="small"
        hoverable
        class="preset"
        @click="openCreate(p)"
      >
        <div class="preset-inner">
          <span class="dot" :style="{ background: p.accent }" />
          <div class="preset-text">
            <strong>{{ p.name }}</strong>
            <em>{{ p.model }}</em>
          </div>
          <n-icon class="arrow" :size="14"><ArrowForwardOutline /></n-icon>
        </div>
      </n-card>
    </section>

    <n-spin :show="loading">
      <div v-if="rows.length" class="cards">
        <n-card v-for="row in rows" :key="row.id" size="small" class="card">
          <template #header>
            <div class="card-title">
              <h4>{{ row.name }}</h4>
              <n-tag v-if="row.id === status?.primaryId" type="primary" size="small" :bordered="false">主用</n-tag>
              <n-tag v-if="row.supportsTools" size="small" :bordered="false">工具</n-tag>
              <n-tag :type="stateType(row)" size="small" :bordered="false">{{ stateLabel(row) }}</n-tag>
            </div>
          </template>
          <template #header-extra>
            <n-dropdown :options="menuOf(row)" trigger="click" @select="(k) => onMenu(k, row)">
              <n-button quaternary circle size="tiny">
                <template #icon><n-icon><EllipsisHorizontalOutline /></n-icon></template>
              </n-button>
            </n-dropdown>
          </template>

          <dl class="meta">
            <div><dt>地址</dt><dd class="mono" :title="row.baseUrl">{{ row.baseUrl }}</dd></div>
            <div><dt>模型</dt><dd class="mono">{{ row.chatModel }}</dd></div>
            <div><dt>优先级</dt><dd>{{ row.priority }}（小者优先）</dd></div>
          </dl>

          <n-alert
            v-if="row._test"
            :type="row._test.ok ? 'success' : 'error'"
            :bordered="false"
            class="test-line"
            :show-icon="true"
          >
            <span v-if="row._test.ok">
              连通正常 · {{ row._test.latencyMs }}ms · 模型回复「{{ row._test.reply || '-' }}」
            </span>
            <span v-else>连接失败 · {{ row._test.message }}</span>
          </n-alert>

          <template #action>
            <n-space :size="8">
              <n-button size="small" :loading="row._testing" @click="test(row)">测试连接</n-button>
              <n-button size="small" quaternary @click="openEdit(row)">编辑</n-button>
            </n-space>
          </template>
        </n-card>
      </div>

      <n-empty v-else-if="!loading" description="还没有配置模型，点上方服务商快速开始" class="empty">
        <template #extra>
          <n-button size="small" @click="openCreate(presets[0])">先用 DeepSeek</n-button>
        </template>
      </n-empty>
    </n-spin>

    <n-modal
      v-model:show="showModal"
      preset="card"
      :title="form.id ? '编辑配置' : '新增配置'"
      :style="{ width: '560px' }"
    >
      <n-form :model="form" label-placement="top" :show-require-mark="false">
        <n-form-item label="服务商">
          <n-select v-model:value="form.presetKey" :options="presetOptions" @update:value="onPresetChange" />
        </n-form-item>

        <n-form-item label="接口地址" required>
          <n-input v-model:value="form.baseUrl" placeholder="https://api.deepseek.com" class="mono" />
          <template #feedback>
            <span class="tip">填根地址即可，不要带 <code>/chat/completions</code> 或 <code>/anthropic</code></span>
          </template>
        </n-form-item>

        <n-form-item label="密钥" :required="!form.id">
          <n-input
            v-model:value="form.apiKey"
            type="password"
            show-password-on="click"
            :placeholder="form.id ? '留空表示不修改' : 'sk-...'"
            class="mono"
          />
        </n-form-item>

        <n-form-item label="模型名">
          <n-input v-model:value="form.chatModel" placeholder="deepseek-chat" class="mono" />
        </n-form-item>

        <n-form-item label="优先级">
          <n-input-number v-model:value="form.priority" :min="1" :max="999" :step="10" style="width:160px" />
          <template #feedback>
            <span class="tip">数值越小越优先；主厂商失败会自动切到下一家</span>
          </template>
        </n-form-item>

        <n-form-item label="支持工具调用" style="margin-top: 8px">
          <n-switch v-model:value="form.supportsToolsBool" />
          <template #feedback>
            <span class="tip">购票助手和 AI 上片需要模型支持 function calling</span>
          </template>
        </n-form-item>

        <n-collapse arrow-placement="left">
          <n-collapse-item title="高级设置" name="adv">
            <n-form-item label="向量模型（知识库检索用，可留空）">
              <n-input v-model:value="form.embedModel" placeholder="留空表示该服务不提供 embedding" class="mono" />
            </n-form-item>
            <div class="grid-2">
              <n-form-item label="温度">
                <n-input-number v-model:value="form.temperature" :min="0" :max="2" :step="0.1" />
              </n-form-item>
              <n-form-item label="最大输出">
                <n-input-number v-model:value="form.maxTokens" :min="64" :max="8192" :step="128" />
              </n-form-item>
            </div>
            <div class="grid-2">
              <n-form-item label="超时（毫秒）">
                <n-input-number v-model:value="form.timeoutMs" :min="1000" :max="120000" :step="1000" />
              </n-form-item>
              <n-form-item label="启用">
                <n-switch v-model:value="form.enabledBool" />
              </n-form-item>
            </div>
          </n-collapse-item>
        </n-collapse>
      </n-form>

      <template #footer>
        <n-space justify="space-between" align="center">
          <n-button v-if="form.id" text type="error" @click="remove(form)">删除该配置</n-button>
          <span v-else />
          <n-space>
            <n-button @click="showModal = false">取消</n-button>
            <n-button type="primary" :loading="saving" @click="save">保存</n-button>
          </n-space>
        </n-space>
      </template>
    </n-modal>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted, onBeforeUnmount } from 'vue'
import { createDiscreteApi } from 'naive-ui'
import {
  AddOutline, ArrowForwardOutline, EllipsisHorizontalOutline,
} from '@vicons/ionicons5'
import api from '@/utils/api'

const { message } = createDiscreteApi(['message'])

const presets = [
  { key: 'deepseek', name: 'DeepSeek', baseUrl: 'https://api.deepseek.com', chatModel: 'deepseek-chat', embedModel: '', accent: '#4d6bfe' },
  { key: 'qwen', name: '通义千问', baseUrl: 'https://dashscope.aliyuncs.com/compatible-mode/v1', chatModel: 'qwen-plus', embedModel: 'text-embedding-v3', accent: '#615ced' },
  { key: 'zhipu', name: '智谱 GLM', baseUrl: 'https://open.bigmodel.cn/api/paas/v4', chatModel: 'glm-4-flash', embedModel: 'embedding-3', accent: '#1a9c78' },
  { key: 'openai', name: 'OpenAI', baseUrl: 'https://api.openai.com/v1', chatModel: 'gpt-4o-mini', embedModel: 'text-embedding-3-small', accent: '#10a37f' },
  { key: 'ollama', name: '本地 Ollama', baseUrl: 'http://localhost:11434/v1', chatModel: 'qwen2.5:7b', embedModel: 'bge-m3', accent: '#9aa0a6' },
  { key: 'custom', name: '自定义', baseUrl: '', chatModel: '', embedModel: '', accent: '#9aa0a6' },
]

const presetOptions = presets.map((p) => ({ label: p.name, value: p.key }))

const rows = ref([])
const status = ref(null)
const loading = ref(false)
const saving = ref(false)
const showModal = ref(false)
let statusTimer = null

const emptyForm = () => ({
  id: null,
  presetKey: 'deepseek',
  name: 'DeepSeek',
  baseUrl: 'https://api.deepseek.com',
  apiKey: '',
  chatModel: 'deepseek-chat',
  embedModel: '',
  temperature: 0.7,
  maxTokens: 1024,
  timeoutMs: 30000,
  enabledBool: true,
  isDefaultBool: false,
  priority: 100,
  supportsToolsBool: true,
})

const form = reactive(emptyForm())

const menuOf = (row) => [
  { label: '设为优先', key: 'default' },
  { label: row.enabled ? '停用' : '启用', key: 'toggle' },
  { label: '删除', key: 'delete' },
]

async function onMenu(key, row) {
  if (key === 'delete') {
    remove(row)
    return
  }
  const body = {
    name: row.name,
    baseUrl: row.baseUrl,
    chatModel: row.chatModel,
    embedModel: row.embedModel,
    temperature: Number(row.temperature ?? 0.7),
    maxTokens: row.maxTokens,
    timeoutMs: row.timeoutMs,
    enabled: key === 'toggle' ? (row.enabled ? 0 : 1) : row.enabled,
    isDefault: key === 'default' ? 1 : row.isDefault,
    priority: key === 'default' ? 1 : row.priority,
    supportsTools: row.supportsTools,
  }
  await api.put(`/ai/admin/configs/${row.id}`, body)
  await load()
}

async function load() {
  loading.value = true
  try {
    const res = await api.get('/ai/admin/configs')
    const keep = new Map(rows.value.map((r) => [r.id, r._test]))
    rows.value = (res.data || []).map((r) => ({ ...r, _test: keep.get(r.id) || null }))
    await refreshStatus()
  } finally {
    loading.value = false
  }
}

async function refreshStatus() {
  try {
    const res = await api.get('/ai/admin/configs/status')
    status.value = res.data
    const map = new Map((res.data?.providers || []).map((p) => [p.id, p]))
    rows.value = rows.value.map((r) => ({ ...r, _status: map.get(r.id) || null }))
  } catch {
    // 状态接口失败不影响配置列表
  }
}

function stateType(row) {
  const state = row._status?.state
  if (state === 'UP') return 'success'
  if (state === 'COOLING') return 'warning'
  return 'default'
}

function stateLabel(row) {
  const state = row._status?.state
  if (state === 'UP') return '正常'
  if (state === 'COOLING') return `冷却 ${row._status.cooldownSeconds}s`
  return row.enabled ? '未启用' : '停用'
}

function openCreate(preset) {
  Object.assign(form, emptyForm())
  if (preset) {
    form.presetKey = preset.key
    form.name = preset.name
    form.baseUrl = preset.baseUrl
    form.chatModel = preset.chatModel
    form.embedModel = preset.embedModel
  }
  showModal.value = true
}

function onPresetChange(key) {
  const p = presets.find((x) => x.key === key)
  if (!p) return
  form.name = p.name
  form.baseUrl = p.baseUrl
  form.chatModel = p.chatModel
  form.embedModel = p.embedModel
}

function openEdit(row) {
  Object.assign(form, emptyForm(), {
    id: row.id,
    presetKey: 'custom',
    name: row.name,
    baseUrl: row.baseUrl,
    apiKey: '',
    chatModel: row.chatModel,
    embedModel: row.embedModel || '',
    temperature: Number(row.temperature ?? 0.7),
    maxTokens: row.maxTokens ?? 1024,
    timeoutMs: row.timeoutMs ?? 30000,
    enabledBool: !!row.enabled,
    isDefaultBool: !!row.isDefault,
    priority: row.priority ?? 100,
    supportsToolsBool: row.supportsTools !== 0,
  })
  showModal.value = true
}

async function save() {
  if (!form.name || !form.baseUrl || !form.chatModel) {
    message.warning('服务商名称、接口地址与模型名为必填')
    return
  }
  if (!form.id && !form.apiKey) {
    message.warning('新增配置需要填写密钥')
    return
  }
  saving.value = true
  try {
    const body = {
      name: form.name,
      baseUrl: form.baseUrl,
      apiKey: form.apiKey || undefined,
      chatModel: form.chatModel,
      embedModel: form.embedModel || null,
      temperature: form.temperature,
      maxTokens: form.maxTokens,
      timeoutMs: form.timeoutMs,
      enabled: form.enabledBool ? 1 : 0,
      isDefault: form.isDefaultBool ? 1 : 0,
      priority: form.priority,
      supportsTools: form.supportsToolsBool ? 1 : 0,
    }
    if (form.id) {
      await api.put(`/ai/admin/configs/${form.id}`, body)
      message.success('已保存')
    } else {
      await api.post('/ai/admin/configs', body)
      message.success('已添加，建议点一次「测试连接」确认可用')
    }
    showModal.value = false
    await load()
  } finally {
    saving.value = false
  }
}

async function remove(row) {
  await api.delete(`/ai/admin/configs/${row.id}`)
  message.success('已删除')
  showModal.value = false
  await load()
}

async function test(row) {
  row._testing = true
  row._test = null
  try {
    const res = await api.post(`/ai/admin/configs/${row.id}/test`)
    row._test = res.data
    if (res.data?.hint) {
      message.info(res.data.hint, { duration: 5000 })
    }
    await refreshStatus()
  } finally {
    row._testing = false
  }
}

onMounted(() => {
  load()
  statusTimer = setInterval(refreshStatus, 15000)
})

onBeforeUnmount(() => {
  if (statusTimer) clearInterval(statusTimer)
})
</script>

<style scoped>
.ai-config {
  padding: 4px 2px 24px;
}

.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 24px;
  margin-bottom: 20px;
}

.page-head h2 {
  margin: 0 0 6px;
  font-size: 18px;
  font-weight: 600;
}

.page-head p {
  margin: 0;
  font-size: 13px;
  line-height: 1.7;
  color: rgba(255, 255, 255, 0.55);
  max-width: 640px;
}

.status-line {
  margin-bottom: 18px;
}

.presets {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(176px, 1fr));
  gap: 12px;
  margin-bottom: 22px;
}

.preset {
  cursor: pointer;
}

.preset :deep(.n-card__content) {
  padding: 12px 14px;
}

.preset-inner {
  display: flex;
  align-items: center;
  gap: 10px;
}

.dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  flex: none;
}

.preset-text {
  display: flex;
  flex-direction: column;
  gap: 2px;
  flex: 1;
  min-width: 0;
}

.preset-text strong {
  font-size: 13px;
  font-weight: 600;
}

.preset-text em {
  font-style: normal;
  font-size: 11px;
  color: rgba(255, 255, 255, 0.45);
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.arrow {
  color: rgba(255, 255, 255, 0.3);
  flex: none;
}

.cards {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(340px, 1fr));
  gap: 14px;
}

.card-title {
  display: flex;
  align-items: center;
  gap: 8px;
}

.card-title h4 {
  margin: 0;
  font-size: 15px;
  font-weight: 600;
}

.meta {
  margin: 0 0 4px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.meta div {
  display: flex;
  gap: 10px;
  font-size: 12.5px;
}

.meta dt {
  color: rgba(255, 255, 255, 0.45);
  flex: none;
  width: 48px;
  white-space: nowrap;
}

.meta dd {
  margin: 0;
  color: rgba(255, 255, 255, 0.78);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.test-line {
  margin-top: 10px;
}

.test-line :deep(.n-alert-body) {
  font-size: 12.5px;
}

.mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
}

.empty {
  padding: 48px 0;
}

.tip {
  font-size: 12px;
  color: rgba(255, 255, 255, 0.4);
}

.tip code {
  background: rgba(255, 255, 255, 0.08);
  padding: 1px 5px;
  border-radius: 4px;
  font-size: 11.5px;
}

.grid-2 {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 0 16px;
}
</style>
