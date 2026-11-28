<template>
  <div class="page">
    <el-card shadow="never" v-loading="loading">
      <template #header>
        <div class="card-header">
          <span>我的兴趣画像（实时特征）</span>
          <el-button type="primary" plain size="small" @click="load">刷新</el-button>
        </div>
      </template>

      <el-empty
        v-if="!profile || (profile.topCategories.length === 0 && profile.topKeywords.length === 0)"
        description="暂无兴趣数据，多浏览 / 搜索 / 投递岗位后会自动生成"
      />

      <template v-else>
        <el-row :gutter="24">
          <el-col :span="12">
            <h4>长期兴趣 · 岗位类别 Top {{ profile.topCategories.length }}</h4>
            <div v-for="item in profile.topCategories" :key="item.name" class="bar-row">
              <span class="bar-label">{{ item.name }}</span>
              <el-progress :percentage="percent(item.score, maxCatScore)" :stroke-width="14" :show-text="false" />
              <span class="bar-score">{{ item.score.toFixed(1) }}</span>
            </div>
          </el-col>
          <el-col :span="12">
            <h4>长期兴趣 · 关键词 Top {{ profile.topKeywords.length }}</h4>
            <div v-for="item in profile.topKeywords" :key="item.name" class="bar-row">
              <span class="bar-label">{{ item.name }}</span>
              <el-progress :percentage="percent(item.score, maxKwScore)" :stroke-width="14" :show-text="false" />
              <span class="bar-score">{{ item.score.toFixed(1) }}</span>
            </div>
          </el-col>
        </el-row>

        <el-divider />
        <h4>近 {{ profile.windowHours }} 小时热门类别（滑动窗口）</h4>
        <div v-if="profile.recentTopCategories.length === 0">
          <el-text type="info">窗口期内暂无行为记录</el-text>
        </div>
        <div v-else class="tag-cloud">
          <el-tag v-for="item in profile.recentTopCategories" :key="item.name" class="tag-item" effect="plain">
            {{ item.name }}<span class="tag-count">{{ item.score }}</span>
          </el-tag>
        </div>

        <el-divider />
        <el-alert type="info" :closable="false" show-icon>
          数据链路：前端埋点 → Kafka(user-behavior-topic) → 实时特征消费者 → Redis 聚合（ZSet 累计 + 滑动窗口）。
          每次行为实时更新，无需离线计算；在线打分可在此特征基础上扩展。
        </el-alert>
      </template>
    </el-card>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { recommendApi } from '@/api'
import type { FeatureProfile } from '@/types/api'

const profile = ref<FeatureProfile | null>(null)
const loading = ref(false)

async function load() {
  loading.value = true
  try {
    profile.value = await recommendApi.myFeatures(10)
  } finally {
    loading.value = false
  }
}

const maxCatScore = computed(() =>
  Math.max(1, ...(profile.value?.topCategories.map((i) => i.score) ?? [1]))
)
const maxKwScore = computed(() =>
  Math.max(1, ...(profile.value?.topKeywords.map((i) => i.score) ?? [1]))
)
function percent(score: number, max: number) {
  return Math.round((score / max) * 100)
}

onMounted(load)
</script>

<style scoped>
.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}
.bar-row {
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 8px 0;
}
.bar-label {
  width: 110px;
  font-size: 13px;
}
.bar-score {
  width: 50px;
  text-align: right;
  font-size: 12px;
  color: #8a94a6;
}
.bar-row .el-progress {
  flex: 1;
}
.tag-cloud {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.tag-count {
  color: #409eff;
  margin-left: 4px;
}
</style>
