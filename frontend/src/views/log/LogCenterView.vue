<template>
  <div class="page">
    <el-row :gutter="16" class="summary-row">
      <el-col v-for="card in summaryCards" :key="card.label" :span="6">
        <el-card shadow="never" class="stat-card">
          <div class="stat-label">{{ card.label }}</div>
          <div class="stat-value">
            {{ card.value }}<span class="unit">{{ card.unit }}</span>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <el-card shadow="never">
      <el-tabs v-model="activeTab" @tab-change="handleTabChange">
        <el-tab-pane label="系统日志" name="system" />
        <el-tab-pane label="操作日志" name="operation" />
        <el-tab-pane label="登录日志" name="login" />
      </el-tabs>

      <div class="filter-bar">
        <template v-if="activeTab === 'login'">
          <el-input
            v-model="loginForm.username"
            placeholder="账号"
            clearable
            style="width: 160px"
            @keyup.enter="search"
          />
          <el-select v-model="loginForm.loginType" placeholder="登录方式" clearable style="width: 150px">
            <el-option label="密码" value="PASSWORD" />
            <el-option label="短信" value="SMS" />
            <el-option label="邮箱" value="EMAIL" />
          </el-select>
          <el-select v-model="loginForm.status" placeholder="状态" clearable style="width: 120px">
            <el-option label="成功" :value="1" />
            <el-option label="失败" :value="0" />
          </el-select>
          <el-date-picker
            v-model="loginDateRange"
            type="daterange"
            range-separator="至"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            value-format="YYYY-MM-DD"
            style="width: 260px"
          />
        </template>

        <template v-else>
          <el-input
            v-model="operationForm.username"
            placeholder="操作人账号"
            clearable
            style="width: 160px"
            @keyup.enter="search"
          />
          <el-input
            v-model="operationForm.module"
            placeholder="模块，如 auth / job"
            clearable
            style="width: 180px"
            @keyup.enter="search"
          />
          <el-select v-model="operationForm.status" placeholder="状态" clearable style="width: 120px">
            <el-option label="成功" :value="1" />
            <el-option label="失败" :value="0" />
          </el-select>
          <el-date-picker
            v-model="operationDateRange"
            type="daterange"
            range-separator="至"
            start-placeholder="开始日期"
            end-placeholder="结束日期"
            value-format="YYYY-MM-DD"
            style="width: 260px"
          />
        </template>

        <el-button type="primary" @click="search">查询</el-button>
        <el-button @click="resetFilters">重置</el-button>
      </div>

      <el-table v-loading="loading" :data="tableData" stripe border>
        <template v-if="activeTab === 'login'">
          <el-table-column prop="id" label="ID" width="80" />
          <el-table-column prop="username" label="账号" min-width="130" />
          <el-table-column label="登录方式" width="110">
            <template #default="{ row }">{{ loginTypeLabel(row.loginType) }}</template>
          </el-table-column>
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag :type="row.status === 1 ? 'success' : 'danger'">
                {{ row.status === 1 ? '成功' : '失败' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="clientIp" label="IP" width="140" />
          <el-table-column prop="failReason" label="失败原因" min-width="180" show-overflow-tooltip />
          <el-table-column prop="loginTime" label="登录时间" width="180" />
        </template>

        <template v-else>
          <el-table-column prop="id" label="ID" width="80" />
          <el-table-column prop="username" label="操作人" min-width="120" />
          <el-table-column prop="module" label="模块" width="110" />
          <el-table-column prop="operation" label="操作" min-width="160" show-overflow-tooltip />
          <el-table-column prop="httpMethod" label="方法" width="90" />
          <el-table-column prop="requestUri" label="请求地址" min-width="210" show-overflow-tooltip />
          <el-table-column label="状态" width="100">
            <template #default="{ row }">
              <el-tag :type="row.status === 1 ? 'success' : 'danger'">
                {{ row.status === 1 ? '成功' : '失败' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="耗时" width="100">
            <template #default="{ row }">{{ row.costMs ?? '-' }} ms</template>
          </el-table-column>
          <el-table-column prop="createTime" label="时间" width="180" />
        </template>
      </el-table>

      <el-pagination
        class="pager"
        layout="total, prev, pager, next, sizes"
        :total="total"
        :page-size="size"
        :current-page="page"
        :page-sizes="[10, 20, 50, 100]"
        @current-change="handlePageChange"
        @size-change="handleSizeChange"
      />
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { logApi } from '@/api'
import type { LoginLogItem, LogSummary, OperationLogItem } from '@/types/api'

type LogTab = 'system' | 'operation' | 'login'

const activeTab = ref<LogTab>('system')
const loading = ref(false)
const tableData = ref<Array<OperationLogItem | LoginLogItem>>([])
const total = ref(0)
const page = ref(1)
const size = ref(20)
const summary = ref<LogSummary | null>(null)

const operationForm = reactive({
  username: '',
  module: '',
  status: undefined as number | undefined
})
const loginForm = reactive({
  username: '',
  loginType: '',
  status: undefined as number | undefined
})
const operationDateRange = ref<[string, string] | []>([])
const loginDateRange = ref<[string, string] | []>([])

const summaryCards = computed(() => [
  { label: '操作总量', value: summary.value?.operations.total ?? 0, unit: '次' },
  { label: '操作失败', value: summary.value?.operations.fail ?? 0, unit: '次' },
  { label: '登录总量', value: summary.value?.login.total ?? 0, unit: '次' },
  { label: '登录失败', value: summary.value?.login.fail ?? 0, unit: '次' }
])

function loginTypeLabel(type?: string): string {
  const map: Record<string, string> = { PASSWORD: '密码', SMS: '短信', EMAIL: '邮箱' }
  return map[type || ''] || type || '-'
}

function dateParams(range: [string, string] | []): { begin?: string; end?: string } {
  if (!range || range.length !== 2) return {}
  return { begin: range[0], end: range[1] }
}

async function loadSummary() {
  try {
    summary.value = await logApi.summary(7)
  } catch {
    // 概览失败不阻断日志表格展示
  }
}

async function loadOperations() {
  const params = {
    page: page.value,
    size: size.value,
    username: operationForm.username || undefined,
    module: operationForm.module || undefined,
    status: operationForm.status,
    ...dateParams(operationDateRange.value)
  }
  const data = await logApi.operationPage(params)
  tableData.value = data.records
  total.value = data.total
}

async function loadLogin() {
  const params = {
    page: page.value,
    size: size.value,
    username: loginForm.username || undefined,
    loginType: loginForm.loginType || undefined,
    status: loginForm.status,
    ...dateParams(loginDateRange.value)
  }
  const data = await logApi.loginPage(params)
  tableData.value = data.records
  total.value = data.total
}

/** 系统日志当前复用操作日志；后续若后端补应用日志接口，可在这里切换。 */
async function loadSystem() {
  await loadOperations()
}

async function load() {
  loading.value = true
  try {
    if (activeTab.value === 'login') {
      await loadLogin()
    } else if (activeTab.value === 'operation') {
      await loadOperations()
    } else {
      await loadSystem()
    }
  } finally {
    loading.value = false
  }
}

function search() {
  page.value = 1
  void load()
}

function resetFilters() {
  operationForm.username = ''
  operationForm.module = ''
  operationForm.status = undefined
  loginForm.username = ''
  loginForm.loginType = ''
  loginForm.status = undefined
  operationDateRange.value = []
  loginDateRange.value = []
  search()
}

function handleTabChange() {
  page.value = 1
  void load()
}

function handlePageChange(newPage: number) {
  page.value = newPage
  void load()
}

function handleSizeChange(newSize: number) {
  size.value = newSize
  page.value = 1
  void load()
}

onMounted(() => {
  void loadSummary()
  void load()
})
</script>

<style scoped>
.page {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.summary-row {
  margin-bottom: 0;
}

.stat-card {
  border-radius: 10px;
}

.stat-label {
  color: #8a94a6;
  font-size: 13px;
}

.stat-value {
  margin-top: 8px;
  font-size: 26px;
  font-weight: 600;
  color: #1f2d3d;
}

.unit {
  margin-left: 4px;
  font-size: 13px;
  color: #8a94a6;
  font-weight: 400;
}

.filter-bar {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  align-items: center;
  margin-bottom: 16px;
}

.pager {
  margin-top: 16px;
  justify-content: flex-end;
}
</style>
