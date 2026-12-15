<template>
  <div class="manage-page">
    <div class="page-header">
      <h3 class="page-title">🧾 发票管理</h3>
    </div>

    <n-card class="search-card">
      <n-form inline label-placement="left" label-width="auto" :model="searchForm">
        <n-form-item label="状态">
          <n-select
            v-model:value="searchForm.status"
            :options="statusOptions"
            placeholder="全部状态"
            clearable
            style="width: 150px"
          />
        </n-form-item>
        <n-form-item>
          <n-space>
            <n-button type="primary" @click="refresh">查询</n-button>
            <n-button @click="resetSearch">重置</n-button>
          </n-space>
        </n-form-item>
      </n-form>
    </n-card>

    <n-data-table
      :columns="columns"
      :data="invoices"
      :loading="loading"
      :row-key="(r) => r.id"
      :bordered="false"
      striped
    />

    <div style="display:flex; justify-content:flex-end; margin-top:16px">
      <n-pagination
        v-model:page="pagination.page"
        v-model:page-size="pagination.pageSize"
        :page-sizes="pagination.pageSizes"
        :item-count="pagination.itemCount"
        show-size-picker
        @update:page="fetchInvoices"
        @update:page-size="handlePageSizeChange"
      />
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, h } from 'vue'
import api from '@/utils/api'
import { createDiscreteApi, NButton, NTag } from 'naive-ui'

const { message, dialog } = createDiscreteApi(['message', 'dialog'])

const invoices = ref([])
const loading = ref(false)

const searchForm = reactive({ status: '' })
const pagination = reactive({
  page: 1,
  pageSize: 10,
  pageSizes: [10, 20, 50],
  itemCount: 0,
})

const statusOptions = [
  { label: '待开具', value: 'pending' },
  { label: '已开具', value: 'issued' },
]

const columns = computed(() => [
  { key: 'id', title: '申请号', width: 80 },
  { key: 'orderId', title: '订单号', width: 80 },
  { key: 'userName', title: '用户', width: 100 },
  { key: 'movieTitle', title: '影片', width: 150 },
  {
    key: 'amount',
    title: '金额',
    width: 100,
    render: (row) => h('span', { style: { color: '#ff9f1c', fontWeight: '700' } }, '¥' + Number(row.amount || 0).toFixed(2)),
  },
  {
    key: 'title',
    title: '发票抬头',
    width: 200,
    render: (row) => h('div', {}, [
      h('div', {}, row.title || ''),
      h('div', { style: { color: '#888', fontSize: '12px' } },
        (row.titleType === 'company' ? '单位 · ' : '个人') + (row.taxNo || '无税号')),
    ]),
  },
  { key: 'email', title: '接收邮箱', width: 170, render: (row) => row.email || '—' },
  {
    key: 'status',
    title: '状态',
    width: 100,
    render: (row) => h(NTag, {
      type: row.status === 'issued' ? 'success' : 'warning',
      size: 'small',
      bordered: false,
    }, () => (row.status === 'issued' ? '已开具' : '待开具')),
  },
  {
    key: 'createTime',
    title: '申请时间',
    width: 160,
    render: (row) => (row.createTime ? row.createTime.replace('T', ' ').substring(0, 16) : ''),
  },
  {
    title: '操作',
    key: 'actions',
    width: 110,
    fixed: 'right',
    render: (row) => (row.status === 'issued'
      ? h('span', { style: { color: '#6fcf97', fontSize: '12px' } }, '已完成')
      : h(NButton, { size: 'small', type: 'primary', text: true, onClick: () => issue(row) }, () => '开具')),
  },
])

function issue(row) {
  dialog.warning({
    title: '开具发票',
    content: '确认已为订单 #' + row.orderId + ' 开具电子发票？开具后会通知用户。',
    positiveText: '确认开具',
    negativeText: '取消',
    onPositiveClick: async () => {
      try {
        await api.put(`/admin/invoices/${row.id}/issue`)
        message.success('已标记为已开具')
        fetchInvoices()
      } catch { /* handled */ }
    },
  })
}

function handlePageSizeChange(size) {
  pagination.pageSize = size
  pagination.page = 1
  fetchInvoices()
}

function resetSearch() {
  searchForm.status = ''
  pagination.page = 1
  fetchInvoices()
}

function refresh() {
  pagination.page = 1
  fetchInvoices()
}

async function fetchInvoices() {
  loading.value = true
  try {
    const params = { page: pagination.page, size: pagination.pageSize }
    if (searchForm.status) params.status = searchForm.status
    const res = await api.get('/admin/invoices', { params })
    invoices.value = res.data?.records || []
    pagination.itemCount = res.data?.total || 0
  } catch { /* handled */ }
  loading.value = false
}

onMounted(fetchInvoices)
</script>

<style scoped>
.manage-page {
  padding: 4px;
}

.page-header {
  margin-bottom: 16px;
}

.page-title {
  margin: 0;
  font-size: 1.15rem;
  letter-spacing: 0.5px;
}


.search-card {
  margin-bottom: 14px;
}
</style>
