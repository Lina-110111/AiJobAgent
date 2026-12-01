<template>
  <div class="page">
    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>实习日志 / 面试历史记录</span>
          <div class="filters">
            <SearchBox
              v-model="keyword"
              placeholder="搜索日志内容 / 批阅留言"
              width="260px"
              :fetcher="suggestLogs"
              @search="doSearch"
            />
            <el-tag :type="BASELINE_MODE ? 'warning' : 'success'" effect="plain">
              {{ BASELINE_MODE ? '基线模式：一次性全量渲染' : '懒加载模式：分批滚动加载' }}
            </el-tag>
          </div>
        </div>
      </template>

      <template v-if="searchMode">
        <div v-if="searching" class="log-item">
          <el-text type="info">搜索中…</el-text>
        </div>
        <div v-else-if="!searchHits.length" class="log-item">
          <el-text type="info">没有匹配的实习日志</el-text>
        </div>
        <div v-for="hit in searchHits" :key="'s-' + hit.id" class="log-item">
          <div class="log-line">
            <span class="log-title">日志 #{{ hit.id }} · 第 {{ hit.weekNo ?? '-' }} 周</span>
            <span class="log-date">{{ hit.logDate || '' }}</span>
          </div>
          <div class="log-content" v-html="hit.highlight?.content || ''" />
          <div v-if="hit.highlight?.teacherComment" class="log-content" v-html="hit.highlight.teacherComment" />
        </div>
      </template>

      <template v-else>
        <div v-for="log in visibleLogs" :key="log.id" class="log-item">
          <div class="log-line">
            <span class="log-title">{{ log.title }}</span>
            <span class="log-date">{{ log.date }}</span>
          </div>
          <div class="log-content">{{ log.content }}</div>
        </div>
      </template>

      <div v-if="!searchMode" ref="sentinelRef" class="sentinel">
        <el-text v-if="loading" type="info">加载中…</el-text>
        <el-text v-else-if="!hasMore" type="info">已加载全部日志</el-text>
      </div>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import SearchBox from '@/components/SearchBox.vue'
import { searchApi } from '@/api'
import type { InternLogSearchHit } from '@/types/api'

/** 全文搜索：关键词非空时展示 ES 检索结果（含高亮） */
const keyword = ref('')
const searchHits = ref<InternLogSearchHit[]>([])
const searching = ref(false)
const searchMode = computed(() => keyword.value.trim().length > 0)
const suggestLogs = (kw: string) => searchApi.suggest('intern', kw)

watch(keyword, (value) => {
  if (!value.trim()) {
    searchHits.value = []
  }
})

async function doSearch() {
  if (!searchMode.value) {
    searchHits.value = []
    return
  }
  searching.value = true
  try {
    const data = await searchApi.internLogs({ keyword: keyword.value.trim(), page: 1, size: 20 })
    searchHits.value = data.records
  } finally {
    searching.value = false
  }
}

/**
 * 【A-1 提速 · 长列表懒加载】
 *
 * 实习日志 / 历史记录属于长列表：首屏只渲染第一批，底部触发区进入可视区域后再追加下一批。
 * BASELINE_MODE 用于拍摄优化前对比图：
 * - false（默认）：懒加载模式，首批 PAGE_SIZE 条，滚动追加；
 * - true：基线模式，一次性渲染全部 TOTAL 条，便于在 DevTools 对比首屏 DOM 与长任务。
 */
const BASELINE_MODE = false

const TOTAL = 78
const PAGE_SIZE = 10

interface InternLog {
  id: number
  title: string
  date: string
  content: string
}

const allLogs: InternLog[] = Array.from({ length: TOTAL }, (_, i) => ({
  id: i + 1,
  title: `实习日志第 ${i + 1} 篇`,
  date: `2026-11-${String((i % 28) + 1).padStart(2, '0')}`,
  content: '本周在岗位上参与日常开发任务，记录工作内容、遇到的问题与解决思路，等待辅导员批阅留言。'
}))

const visibleLogs = ref<InternLog[]>([])
const loading = ref(false)
const sentinelRef = ref<HTMLElement | null>(null)
let observer: IntersectionObserver | null = null

const hasMore = computed(() => visibleLogs.value.length < allLogs.length)

function loadMore() {
  if (loading.value || !hasMore.value) return
  loading.value = true
  // 模拟异步追加，便于观察分批渲染
  setTimeout(() => {
    const next = allLogs.slice(visibleLogs.value.length, visibleLogs.value.length + PAGE_SIZE)
    visibleLogs.value.push(...next)
    loading.value = false
    if (!hasMore.value && observer) {
      observer.disconnect()
    }
  }, 120)
}

onMounted(() => {
  if (BASELINE_MODE) {
    // 基线模式：首屏一次性渲染全部条目
    visibleLogs.value = allLogs
    return
  }
  // 懒加载：首批渲染，底部触发区进入可视后追加
  visibleLogs.value = allLogs.slice(0, PAGE_SIZE)
  observer = new IntersectionObserver(
    (entries) => {
      if (entries.some((entry) => entry.isIntersecting)) {
        loadMore()
      }
    },
    { rootMargin: '120px' }
  )
  if (sentinelRef.value) observer.observe(sentinelRef.value)
})

onUnmounted(() => {
  observer?.disconnect()
})
</script>

<style scoped>
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.log-item {
  padding: 14px 0;
  border-bottom: 1px solid #f0f2f5;
}

.log-line {
  display: flex;
  justify-content: space-between;
  margin-bottom: 6px;
}

.log-title {
  font-weight: 600;
  color: #1f2d3d;
}

.log-date {
  color: #8a94a6;
  font-size: 13px;
}

.log-content {
  color: #515a6e;
  font-size: 14px;
  line-height: 1.7;
}

.sentinel {
  padding: 16px 0;
  text-align: center;
}
</style>
