<template>
  <div class="screen">
    <header class="screen-header">
      <h1 class="screen-title">企业投递实时大屏</h1>
      <span class="screen-time">{{ now }}</span>
    </header>

    <section class="cards">
      <div v-for="card in cards" :key="card.label" class="stat-card">
        <div class="stat-label">{{ card.label }}</div>
        <div class="stat-value">{{ card.value }}<span class="unit">{{ card.unit }}</span></div>
      </div>
    </section>

    <section class="charts">
      <el-card shadow="never" class="chart-card">
        <template #header>投递状态分布</template>
        <EChart :option="statusOption" height="260px" />
      </el-card>
      <el-card shadow="never" class="chart-card">
        <template #header>各岗位投递量</template>
        <EChart :option="rankOption" height="260px" />
      </el-card>
      <el-card shadow="never" class="chart-card">
        <template #header>近 7 天投递趋势</template>
        <EChart :option="trendOption" height="260px" />
      </el-card>
    </section>

    <section class="latest-wrap">
      <el-card shadow="never" class="latest-card">
        <template #header>最新投递</template>
        <ul v-if="latest.length" class="latest-list">
          <li v-for="item in latest" :key="item.applicationId" class="latest-item">
            <div class="latest-main">
              <span class="latest-student">{{ item.studentName || '学生' }}</span>
              <span class="latest-job">{{ item.jobTitle }}</span>
            </div>
            <div class="latest-side">
              <el-tag size="small" :type="statusTagType(item.status)">{{ statusLabel(item.status) }}</el-tag>
              <span class="latest-time">{{ formatTime(item.applyTime) }}</span>
            </div>
          </li>
        </ul>
        <el-empty v-else description="等待投递数据…" :image-size="60" />
      </el-card>
    </section>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { Client, type IMessage } from '@stomp/stompjs'
import EChart from '@/components/EChart.vue'
import { jobApi } from '@/api'
import { getToken } from '@/api/request'
import type { ApplyEvent, HrScreenStats } from '@/types/api'

const stats = ref<HrScreenStats | null>(null)
const latest = ref<ApplyEvent[]>([])
const now = ref('')

let client: Client | null = null
let statsTimer: ReturnType<typeof setInterval> | null = null
let clockTimer: ReturnType<typeof setInterval> | null = null

const STATUS_LABEL: Record<string, string> = {
  SUBMITTED: '已投递',
  VIEWED: '已查看',
  INTERVIEW: '面试中',
  OFFER: '已录用',
  REJECTED: '未通过'
}

function statusLabel(status: string): string {
  return STATUS_LABEL[status] || status || '未知'
}

function statusTagType(status: string): 'success' | 'warning' | 'primary' | 'info' {
  if (status === 'OFFER') return 'success'
  if (status === 'INTERVIEW') return 'warning'
  if (status === 'REJECTED') return 'info'
  return 'primary'
}

function formatTime(time?: string): string {
  if (!time) return ''
  const d = new Date(time)
  if (Number.isNaN(d.getTime())) return time
  const pad = (n: number) => String(n).padStart(2, '0')
  return `${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}`
}

function tickClock() {
  const d = new Date()
  const pad = (n: number) => String(n).padStart(2, '0')
  now.value = `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())} ${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`
}

const cards = computed(() => [
  { label: '在招岗位', value: stats.value?.jobCount ?? 0, unit: '个' },
  { label: '累计投递', value: stats.value?.applicationCount ?? 0, unit: '次' },
  { label: '待处理', value: stats.value?.pendingCount ?? 0, unit: '份' },
  {
    label: '面试 / 录用',
    value: (stats.value?.interviewingCount ?? 0) + (stats.value?.offerCount ?? 0),
    unit: '人'
  }
])

const statusOption = computed(() => ({
  tooltip: { trigger: 'item' },
  legend: { bottom: 0, textStyle: { color: '#c6d4e5' } },
  series: [
    {
      type: 'pie',
      radius: ['40%', '66%'],
      avoidLabelOverlap: true,
      label: { color: '#c6d4e5', formatter: '{b}\n{c}' },
      data: stats.value?.statusDistribution ?? []
    }
  ]
}))

const rankOption = computed(() => ({
  tooltip: { trigger: 'axis' },
  grid: { left: 20, right: 20, top: 20, bottom: 40, containLabel: true },
  xAxis: { type: 'category', axisLabel: { color: '#c6d4e5', interval: 0, rotate: 20 } },
  yAxis: { type: 'value', axisLabel: { color: '#c6d4e5' } },
  series: [
    {
      type: 'bar',
      barWidth: '45%',
      itemStyle: { color: '#409eff', borderRadius: [4, 4, 0, 0] },
      data: stats.value?.jobRanking ?? []
    }
  ]
}))

const trendOption = computed(() => ({
  tooltip: { trigger: 'axis' },
  grid: { left: 20, right: 20, top: 20, bottom: 40, containLabel: true },
  xAxis: { type: 'category', axisLabel: { color: '#c6d4e5' } },
  yAxis: { type: 'value', minInterval: 1, axisLabel: { color: '#c6d4e5' } },
  series: [
    {
      type: 'line',
      smooth: true,
      areaStyle: { opacity: 0.15 },
      itemStyle: { color: '#67c23a' },
      data: stats.value?.trend ?? []
    }
  ]
}))

async function loadStats() {
  try {
    const data = await jobApi.applyStats()
    stats.value = data
    latest.value = data.latest ?? []
  } catch {
    // 统计接口尚未上线时静默降级：保留空态，不弹全局错误
  }
}

function applyEvent(event: ApplyEvent) {
  if (!event || !event.applicationId) return
  const index = latest.value.findIndex((item) => item.applicationId === event.applicationId)
  if (index >= 0) {
    latest.value[index] = event
  } else {
    latest.value.unshift(event)
  }
  if (latest.value.length > 30) {
    latest.value = latest.value.slice(0, 30)
  }
  // 收到新投递后刷新一次统计数字与图表
  void loadStats()
}

function resolveWsUrl(token: string): string {
  const base =
    (import.meta.env.VITE_WS_URL as string | undefined) ||
    `${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/ws`
  const sep = base.includes('?') ? '&' : '?'
  return token ? `${base}${sep}token=${encodeURIComponent(token)}` : base
}

function connectWs() {
  const token = getToken()
  if (!token || client) return
  client = new Client({
    brokerURL: resolveWsUrl(token),
    connectHeaders: { Authorization: `Bearer ${token}` },
    reconnectDelay: 4000,
    onConnect: () => {
      client?.subscribe('/topic/job-apply', (frame: IMessage) => {
        try {
          applyEvent(JSON.parse(frame.body) as ApplyEvent)
        } catch {
          // 非 JSON 帧忽略
        }
      })
    }
  })
  client.activate()
}

onMounted(() => {
  tickClock()
  clockTimer = setInterval(tickClock, 1000)
  void loadStats()
  statsTimer = setInterval(() => void loadStats(), 15000)
  connectWs()
})

onBeforeUnmount(() => {
  if (statsTimer) clearInterval(statsTimer)
  if (clockTimer) clearInterval(clockTimer)
  if (client) {
    void client.deactivate()
    client = null
  }
})
</script>

<style scoped>
.screen {
  min-height: 100%;
  background: #0a1929;
  padding: 20px;
  color: #e6f1ff;
}

.screen-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
}

.screen-title {
  margin: 0;
  font-size: 26px;
  font-weight: 700;
  letter-spacing: 2px;
}

.screen-time {
  font-size: 15px;
  color: #9fb6cf;
}

.cards {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 16px;
  margin-bottom: 16px;
}

.stat-card {
  background: rgba(30, 58, 95, 0.55);
  border: 1px solid rgba(64, 158, 255, 0.25);
  border-radius: 12px;
  padding: 18px;
}

.stat-label {
  color: #9fb6cf;
  font-size: 14px;
}

.stat-value {
  margin-top: 10px;
  font-size: 30px;
  font-weight: 700;
}

.unit {
  margin-left: 6px;
  font-size: 13px;
  font-weight: 400;
  color: #9fb6cf;
}

.charts {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 16px;
  margin-bottom: 16px;
}

.chart-card,
.latest-card {
  background: rgba(30, 58, 95, 0.45);
  border: 1px solid rgba(64, 158, 255, 0.2);
  color: #e6f1ff;
}

.chart-card :deep(.el-card__header),
.latest-card :deep(.el-card__header) {
  color: #e6f1ff;
  border-bottom-color: rgba(64, 158, 255, 0.2);
}

.latest-list {
  list-style: none;
  margin: 0;
  padding: 0;
  max-height: 320px;
  overflow-y: auto;
}

.latest-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 12px 4px;
  border-bottom: 1px solid rgba(64, 158, 255, 0.12);
}

.latest-main {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.latest-student {
  font-weight: 600;
}

.latest-job {
  color: #9fb6cf;
  font-size: 13px;
}

.latest-side {
  display: flex;
  align-items: center;
  gap: 10px;
}

.latest-time {
  color: #9fb6cf;
  font-size: 13px;
}
</style>
