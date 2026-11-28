<template>
  <div class="page">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>日志审计</span>
          <el-button type="primary" plain size="small" @click="reload">刷新</el-button>
        </div>
      </template>

      <el-tabs v-model="activeTab" @tab-change="onTabChange">
        <!-- 系统操作日志 -->
        <el-tab-pane label="系统操作日志" name="operation">
          <el-form :inline="true" size="small" class="filter-bar">
            <el-form-item label="模块">
              <el-select v-model="opFilter.module" placeholder="全部" clearable style="width: 160px" @change="resetPage('op')">
                <el-option v-for="m in modules" :key="m" :label="m" :value="m" />
              </el-select>
            </el-form-item>
            <el-form-item label="状态">
              <el-select v-model="opFilter.status" placeholder="全部" clearable style="width: 120px" @change="resetPage('op')">
                <el-option label="成功" :value="1" />
                <el-option label="失败" :value="0" />
              </el-select>
            </el-form-item>
          </el-form>
          <el-table :data="opList" v-loading="opLoading" border stripe size="small" style="width: 100%">
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column prop="username" label="用户" width="110" />
            <el-table-column prop="module" label="模块" width="100" />
            <el-table-column prop="operation" label="操作" min-width="140" show-overflow-tooltip />
            <el-table-column prop="requestUri" label="请求URI" min-width="160" show-overflow-tooltip />
            <el-table-column prop="httpMethod" label="方法" width="80" />
            <el-table-column prop="clientIp" label="IP" width="130" />
            <el-table-column label="状态" width="80">
              <template #default="{ row }">
                <el-tag :type="row.status === 1 ? 'success' : 'danger'" size="small">{{ row.status === 1 ? '成功' : '失败' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="costMs" label="耗时(ms)" width="90" />
            <el-table-column prop="errorMsg" label="异常" min-width="140" show-overflow-tooltip />
            <el-table-column prop="createTime" label="时间" width="170" />
          </el-table>
          <div class="pagination">
            <el-pagination
              v-model:current-page="opPage"
              v-model:page-size="opSize"
              :total="opTotal"
              :page-sizes="[10, 20, 50]"
              layout="total, sizes, prev, pager, next, jumper"
              @size-change="loadOp"
              @current-change="loadOp"
            />
          </div>
        </el-tab-pane>

        <!-- 登录日志 -->
        <el-tab-pane label="登录日志" name="login">
          <el-form :inline="true" size="small" class="filter-bar">
            <el-form-item label="账号">
              <el-input v-model="loginFilter.username" placeholder="账号/手机/邮箱" clearable style="width: 180px" @keyup.enter="resetPage('login')" />
            </el-form-item>
            <el-form-item label="方式">
              <el-select v-model="loginFilter.loginType" placeholder="全部" clearable style="width: 120px" @change="resetPage('login')">
                <el-option label="密码" value="PASSWORD" />
                <el-option label="短信" value="SMS" />
                <el-option label="邮箱" value="EMAIL" />
              </el-select>
            </el-form-item>
            <el-form-item label="状态">
              <el-select v-model="loginFilter.status" placeholder="全部" clearable style="width: 120px" @change="resetPage('login')">
                <el-option label="成功" :value="1" />
                <el-option label="失败" :value="0" />
              </el-select>
            </el-form-item>
          </el-form>
          <el-table :data="loginList" v-loading="loginLoading" border stripe size="small" style="width: 100%">
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column prop="username" label="账号" width="160" />
            <el-table-column prop="loginType" label="方式" width="90" />
            <el-table-column label="状态" width="80">
              <template #default="{ row }">
                <el-tag :type="row.status === 1 ? 'success' : 'danger'" size="small">{{ row.status === 1 ? '成功' : '失败' }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="failReason" label="失败原因" min-width="180" show-overflow-tooltip />
            <el-table-column prop="clientIp" label="IP" width="130" />
            <el-table-column prop="userAgent" label="User-Agent" min-width="200" show-overflow-tooltip />
            <el-table-column prop="loginTime" label="时间" width="170" />
          </el-table>
          <div class="pagination">
            <el-pagination
              v-model:current-page="loginPage"
              v-model:page-size="loginSize"
              :total="loginTotal"
              :page-sizes="[10, 20, 50]"
              layout="total, sizes, prev, pager, next, jumper"
              @size-change="loadLogin"
              @current-change="loadLogin"
            />
          </div>
        </el-tab-pane>

        <!-- 定时任务日志 -->
        <el-tab-pane label="定时任务日志" name="scheduler">
          <el-table :data="schedList" v-loading="schedLoading" border stripe size="small" style="width: 100%">
            <el-table-column prop="id" label="ID" width="70" />
            <el-table-column prop="taskName" label="任务名" width="180" />
            <el-table-column prop="cronExpr" label="Cron" width="150" />
            <el-table-column prop="startTime" label="开始" width="170" />
            <el-table-column prop="endTime" label="结束" width="170" />
            <el-table-column prop="costMs" label="耗时(ms)" width="100" />
            <el-table-column label="状态" width="90">
              <template #default="{ row }">
                <el-tag :type="row.status === 'SUCCESS' ? 'success' : 'danger'" size="small">{{ row.status }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="message" label="消息" min-width="200" show-overflow-tooltip />
          </el-table>
          <div class="pagination">
            <el-pagination
              v-model:current-page="schedPage"
              v-model:page-size="schedSize"
              :total="schedTotal"
              :page-sizes="[10, 20, 50]"
              layout="total, sizes, prev, pager, next, jumper"
              @size-change="loadSched"
              @current-change="loadSched"
            />
          </div>
        </el-tab-pane>
      </el-tabs>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { logApi, schedulerApi } from '@/api'
import type { LoginLog, OperationLog, ScheduleLog } from '@/types/api'

const modules = [
  'auth', 'job', 'resume', 'chat', 'dashboard', 'internship',
  'interview', 'policy', 'user', 'behavior', 'recommend', 'log', 'scheduler', 'rate-limit'
]

const activeTab = ref<'operation' | 'login' | 'scheduler'>('operation')

// 系统操作日志
const opList = ref<OperationLog[]>([])
const opTotal = ref(0)
const opPage = ref(1)
const opSize = ref(10)
const opLoading = ref(false)
const opFilter = ref<{ module?: string; status?: number }>({ module: undefined, status: undefined })

async function loadOp() {
  opLoading.value = true
  try {
    const data = await logApi.operations({ page: opPage.value, size: opSize.value, ...opFilter.value })
    opList.value = data.records
    opTotal.value = data.total
  } finally {
    opLoading.value = false
  }
}

// 登录日志
const loginList = ref<LoginLog[]>([])
const loginTotal = ref(0)
const loginPage = ref(1)
const loginSize = ref(10)
const loginLoading = ref(false)
const loginFilter = ref<{ username?: string; loginType?: string; status?: number }>({})

async function loadLogin() {
  loginLoading.value = true
  try {
    const data = await logApi.login({ page: loginPage.value, size: loginSize.value, ...loginFilter.value })
    loginList.value = data.records
    loginTotal.value = data.total
  } finally {
    loginLoading.value = false
  }
}

// 定时任务日志
const schedList = ref<ScheduleLog[]>([])
const schedTotal = ref(0)
const schedPage = ref(1)
const schedSize = ref(10)
const schedLoading = ref(false)

async function loadSched() {
  schedLoading.value = true
  try {
    const data = await schedulerApi.logs(schedPage.value, schedSize.value)
    schedList.value = data.records
    schedTotal.value = data.total
  } finally {
    schedLoading.value = false
  }
}

function resetPage(which: 'op' | 'login') {
  if (which === 'op') {
    opPage.value = 1
    loadOp()
  } else {
    loginPage.value = 1
    loadLogin()
  }
}

function onTabChange(name: string | number) {
  if (name === 'operation') loadOp()
  else if (name === 'login') loadLogin()
  else if (name === 'scheduler') loadSched()
}

function reload() {
  onTabChange(activeTab.value)
}

onMounted(() => loadOp())
</script>

<style scoped>
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.filter-bar {
  margin-bottom: 12px;
}
.pagination {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}
</style>
