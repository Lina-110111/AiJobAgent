<template>
  <el-autocomplete
    v-model="inner"
    :fetch-suggestions="fetchSuggestions"
    :debounce="300"
    :trigger-on-focus="false"
    :placeholder="placeholder"
    :style="{ width }"
    clearable
    @select="handleSelect"
    @keyup.enter="emitSearch"
  >
    <template #default="{ item }">
      <span class="search-suggest" v-html="highlight(item.value)" />
    </template>
  </el-autocomplete>
</template>

<script setup lang="ts">
import { ref, watch } from 'vue'

/**
 * 统一搜索框组件（全组复用）：
 * - 防抖：输入停止 300ms 后才触发联想请求（el-autocomplete 内置 debounce）
 * - 联想：下拉展示远程建议词，支持键盘上下选择 + 回车
 * - 高亮：建议项中命中的关键词用 em 标签标出（前端转义后高亮）
 */
const props = withDefaults(
  defineProps<{
    modelValue: string
    /** 联想数据源：传入关键词，返回建议词列表 */
    fetcher: (keyword: string) => Promise<string[]>
    placeholder?: string
    width?: string
  }>(),
  { placeholder: '搜索', width: '240px' }
)

const emit = defineEmits<{
  (e: 'update:modelValue', value: string): void
  (e: 'search', value: string): void
}>()

const inner = ref(props.modelValue)

watch(
  () => props.modelValue,
  (value) => {
    if (value !== inner.value) inner.value = value
  }
)
watch(inner, (value) => emit('update:modelValue', value))

interface SuggestItem {
  value: string
}

async function fetchSuggestions(query: string, cb: (items: SuggestItem[]) => void) {
  const keyword = query.trim()
  if (!keyword) {
    cb([])
    return
  }
  try {
    const list = await props.fetcher(keyword)
    cb(list.map((value) => ({ value })))
  } catch {
    cb([])
  }
}

function emitSearch() {
  emit('search', inner.value.trim())
}

function handleSelect(item: SuggestItem) {
  inner.value = item.value
  emitSearch()
}

const ESCAPE_MAP: Record<string, string> = {
  '&': '&amp;',
  '<': '&lt;',
  '>': '&gt;',
  '"': '&quot;',
  "'": '&#39;'
}

function escapeHtml(text: string): string {
  return text.replace(/[&<>"']/g, (char) => ESCAPE_MAP[char] ?? char)
}

/** 先转义再包 em，避免联想词里的 HTML 被当作标签执行 */
function highlight(text: string): string {
  const safe = escapeHtml(text)
  const keyword = props.modelValue.trim()
  if (!keyword) return safe
  const index = safe.toLowerCase().indexOf(keyword.toLowerCase())
  if (index < 0) return safe
  return `${safe.slice(0, index)}<em>${safe.slice(index, index + keyword.length)}</em>${safe.slice(index + keyword.length)}`
}
</script>

<style scoped>
.search-suggest em {
  color: #f5222d;
  font-style: normal;
  font-weight: 600;
}
</style>
