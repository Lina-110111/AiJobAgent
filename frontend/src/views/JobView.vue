<template>
  <div class="page">
    <el-card shadow="never" class="interest-card" v-loading="interestLoading">
      <template #header>
        <div class="card-header">
          <span>我的兴趣标签</span>
          <el-button link type="primary" @click="loadInterests">刷新</el-button>
        </div>
      </template>
      <div v-if="interestTags.length" class="interest-tags">
        <el-tag
          v-for="tag in interestTags"
          :key="tag.key"
          :type="tag.tagType"
          size="large"
          effect="plain"
        >
          {{ tag.name }}<span class="interest-score">{{ tag.score.toFixed(1) }}</span>
        </el-tag>
      </div>
      <el-text v-if="interestTags.length" type="info" size="small" class="interest-source">
        数据来源：Redis 实时特征（行为埋点 → Kafka → 特征聚合，随操作实时更新）
      </el-text>
      <el-empty
        v-else
        :image-size="56"
        description="暂无兴趣标签，浏览、搜索、匹配或投递岗位后会自动生成"
      />
    </el-card>

    <el-card shadow="never">
      <template #header>
        <div class="card-header">
          <span>岗位列表</span>
          <div class="filters">
            <SearchBox
              v-model="keyword"
              placeholder="岗位 / 企业 / 技能关键词"
              width="260px"
              :fetcher="suggestJobs"
              @search="search"
            />
            <el-input v-model="city" placeholder="城市" clearable style="width: 140px"
                      @keyup.enter="search" />
            <el-button type="primary" @click="search">查询</el-button>
            <el-button v-if="canPublish" @click="publishVisible = true">发布岗位</el-button>
          </div>
        </div>
      </template>

      <el-table :data="list" v-loading="loading" stripe>
        <el-table-column label="岗位" min-width="170">
          <template #default="{ row }">
            <span v-if="row.titleHtml" v-html="row.titleHtml" />
            <span v-else>{{ row.title }}</span>
          </template>
        </el-table-column>
        <el-table-column label="企业" min-width="170">
          <template #default="{ row }">
            <span v-if="row.companyHtml" v-html="row.companyHtml" />
            <span v-else>{{ row.companyName }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="city" label="城市" width="100" />
        <el-table-column label="薪资(元/月)" width="150">
          <template #default="{ row }">
            {{ row.salaryMin ? `${row.salaryMin}-${row.salaryMax}` : '面议' }}
          </template>
        </el-table-column>
        <el-table-column prop="educationReq" label="学历" width="90" />
        <el-table-column prop="deadline" label="截止日期" width="130" />
        <el-table-column label="操作" width="200" fixed="right">
          <template #default="{ row }">
            <el-button v-if="isStudent" link type="primary" @click="match(row)">智能匹配</el-button>
            <el-button v-if="isStudent" link type="success" :loading="applyingId === row.id" :disabled="applyingId !== null" @click="apply(row)">一键投递</el-button>
            <el-button v-if="canOffline" link type="danger" @click="offline(row)">下线</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination
        class="pager"
        layout="total, prev, pager, next"
        :total="total"
        :page-size="pageSize"
        :current-page="pageNum"
        @current-change="load"
      />
    </el-card>

    <el-drawer v-model="matchVisible" title="智能匹配结果" size="42%">
      <div v-if="matchResult">
        <el-progress type="dashboard" :percentage="matchResult.matchScore" :width="150" />
        <el-tag class="level" type="success" effect="plain">{{ matchResult.matchLevel }}</el-tag>
        <template v-if="matchResult.matchedSkills.length">
          <h4>命中技能</h4>
          <el-tag v-for="skill in matchResult.matchedSkills" :key="skill" class="tag">{{ skill }}</el-tag>
        </template>
        <template v-if="matchResult.missingSkills.length">
          <h4>缺失技能（建议补齐）</h4>
          <el-tag v-for="skill in matchResult.missingSkills" :key="skill" type="warning" class="tag">{{ skill }}</el-tag>
        </template>
        <h4>打分依据</h4>
        <ul>
          <li v-for="reason in matchResult.scoreReasons" :key="reason">{{ reason }}</li>
        </ul>
        <h4>智能体解读</h4>
        <div v-if="agentView.hasContent" class="agent-explain">
          <el-tag v-if="agentView.level" :type="agentView.levelType" effect="plain" class="level-tag">
            {{ agentView.level }}
          </el-tag>
          <template v-if="agentView.reasons.length">
            <div class="explain-sub">满足点</div>
            <ul><li v-for="(item, i) in agentView.reasons" :key="'r' + i">{{ item }}</li></ul>
          </template>
          <template v-if="agentView.gaps.length">
            <div class="explain-sub">待改进</div>
            <ul><li v-for="(item, i) in agentView.gaps" :key="'g' + i">{{ item }}</li></ul>
          </template>
          <template v-if="agentView.advice.length">
            <div class="explain-sub">投递建议</div>
            <ul><li v-for="(item, i) in agentView.advice" :key="'a' + i">{{ item }}</li></ul>
          </template>
          <div v-if="agentView.engine" class="explain-engine">评分引擎：{{ agentView.engine }}</div>
        </div>
        <el-text v-else type="info" size="small">暂无智能体解读</el-text>
      </div>
    </el-drawer>

    <el-dialog v-model="publishVisible" title="发布岗位" width="640px">
      <el-form :model="publishForm" label-width="90px">
        <el-form-item label="岗位名称"><el-input v-model="publishForm.title" /></el-form-item>
        <el-form-item label="企业名称"><el-input v-model="publishForm.companyName" /></el-form-item>
        <el-form-item label="岗位类别"><el-input v-model="publishForm.jobCategory" placeholder="如：互联网 / 金融 / 制造" /></el-form-item>
        <el-form-item label="工作城市"><el-input v-model="publishForm.city" /></el-form-item>
        <el-form-item label="薪资范围">
          <el-input-number v-model="publishForm.salaryMin" :min="0" :step="1000" />
          <span class="dash">—</span>
          <el-input-number v-model="publishForm.salaryMax" :min="0" :step="1000" />
        </el-form-item>
        <el-form-item label="学历要求">
          <el-select v-model="publishForm.educationReq" style="width: 100%">
            <el-option label="专科" value="专科" />
            <el-option label="本科" value="本科" />
            <el-option label="硕士" value="硕士" />
          </el-select>
        </el-form-item>
        <el-form-item label="任职要求">
          <el-input v-model="publishForm.requirement" type="textarea" :rows="4"
                    placeholder="技能的英文/中文关键词用逗号分隔，便于智能匹配，如：Java,Spring Boot,MySQL" />
        </el-form-item>
        <el-form-item label="岗位职责"><el-input v-model="publishForm.description" type="textarea" :rows="3" /></el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="publishVisible = false">取消</el-button>
        <el-button type="primary" @click="publish">发布</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { recommendApi, jobApi, searchApi } from '@/api'
import SearchBox from '@/components/SearchBox.vue'
import { useUserStore } from '@/store/user'
import { track, trackJob } from '@/utils/track'
import type { JobMatch, JobPost } from '@/types/api'

const userStore = useUserStore()
// 学生专属操作（智能匹配、一键投递）用角色判断
const isStudent = computed(() => userStore.roleCode === 'STUDENT')
// 按钮级权限：显不显示由后端下发的权限码决定，不再写死角色
const canPublish = computed(() => userStore.hasPerm('job:add'))
const canOffline = computed(() => userStore.hasPerm('job:delete'))

/** 列表行：ES 命中时额外带高亮 HTML 片段 */
interface JobRow extends JobPost {
  titleHtml?: string
  companyHtml?: string
}

const list = ref<JobRow[]>([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = 10
const loading = ref(false)
const applyingId = ref<number | null>(null)
const keyword = ref('')
const city = ref('')
/** 搜索联想：走 Elasticsearch 全文索引 */
const suggestJobs = (kw: string) => searchApi.suggest('job', kw)
// 页面进入时间，用于离开时上报停留时长
const pageEnteredAt = Date.now()

interface InterestTag {
  key: string
  name: string
  score: number
  tagType: 'primary' | 'success'
}
const interestTags = ref<InterestTag[]>([])
const interestLoading = ref(false)

const matchVisible = ref(false)
const matchResult = ref<JobMatch | null>(null)

/** 把后端智能体解读收窄成结构化字段，避免在页面上裸露原始 JSON */
function asStringArray(value: unknown): string[] {
  return Array.isArray(value) ? value.map((item) => String(item)).filter(Boolean) : []
}

const agentView = computed(() => {
  const a = matchResult.value?.agentExplanation
  if (!a) {
    return { hasContent: false, level: '', levelType: 'info' as const, reasons: [] as string[], gaps: [] as string[], advice: [] as string[], engine: '' }
  }
  const level = typeof a.matchLevel === 'string' ? a.matchLevel : ''
  const levelType = /较低|不足|待提升|不匹配|差距/.test(level) ? 'warning' : 'success'
  return {
    hasContent: true,
    level,
    levelType,
    reasons: asStringArray(a.reasons),
    gaps: asStringArray(a.gaps),
    advice: asStringArray(a.applicationAdvice),
    engine: typeof a.engine === 'string' ? a.engine : ''
  }
})
const publishVisible = ref(false)
const publishForm = reactive<Record<string, any>>({
  title: '', companyName: '', jobCategory: '互联网', city: '成都',
  salaryMin: 6000, salaryMax: 12000, educationReq: '本科', requirement: '', description: ''
})

async function load(page = 1) {
  pageNum.value = page
  loading.value = true
  try {
    const kw = keyword.value.trim()
    if (kw) {
      // 有关键词走 ES 全文检索，服务端返回高亮片段
      const data = await searchApi.jobs({ keyword: kw, page: pageNum.value, size: pageSize })
      list.value = data.records.map((hit) => ({
        ...(hit as unknown as JobPost),
        titleHtml: hit.highlight?.title,
        companyHtml: hit.highlight?.companyName
      }))
      total.value = data.total
    } else {
      const data = await jobApi.list({ pageNum: pageNum.value, pageSize, keyword: '', city: city.value })
      list.value = data.records
      total.value = data.total
    }
  } finally {
    loading.value = false
  }
}

function search() {
  // 有关键词才记 SEARCH，空查询按普通翻页处理
  if (keyword.value.trim()) {
    track('SEARCH', { keywords: keyword.value.trim(), extra: { city: city.value.trim() } })
  }
  void load(1)
}

async function loadInterests() {
  interestLoading.value = true
  try {
    // 直接读 P3 写进 Redis 的实时特征，不在前端重算
    const data = await recommendApi.myFeatures(6)
    interestTags.value = [
      ...data.topCategories.map((item) => ({
        key: `category-${item.name}`,
        name: item.name,
        score: item.score,
        tagType: 'primary' as const
      })),
      ...data.topKeywords.map((item) => ({
        key: `keyword-${item.name}`,
        name: item.name,
        score: item.score,
        tagType: 'success' as const
      }))
    ]
  } catch {
    // 未登录或接口异常时保持上一次结果，不打断岗位浏览
  } finally {
    interestLoading.value = false
  }
}

async function match(row: JobPost) {
  trackJob('CLICK', row, { extra: { action: 'match' } })
  matchResult.value = await jobApi.match(row.id)
  matchVisible.value = true
}

async function apply(row: JobPost) {
  // 投递中禁止重复点击；失败提示由请求拦截器统一弹出
  if (applyingId.value !== null) return
  applyingId.value = row.id
  try {
    await jobApi.apply(row.id)
    trackJob('APPLY', row)
    ElMessage.success('投递成功，通知正在后台发送…')
  } finally {
    applyingId.value = null
  }
}

async function offline(row: JobPost) {
  await jobApi.offline(row.id)
  ElMessage.success('岗位已下线')
  load(pageNum.value)
}

async function publish() {
  if (!publishForm.title || !publishForm.companyName || !publishForm.requirement) {
    ElMessage.warning('岗位名称、企业名称、任职要求为必填项')
    return
  }
  if (Number(publishForm.salaryMin) > Number(publishForm.salaryMax)) {
    ElMessage.warning('薪资下限不能高于薪资上限')
    return
  }
  await jobApi.publish({ ...publishForm })
  ElMessage.success('岗位发布成功')
  publishVisible.value = false
  load(1)
}

onMounted(() => {
  track('VIEW')
  void load()
  void loadInterests()
})

onBeforeUnmount(() => {
  track('STAY', {
    staySeconds: Math.max(1, Math.round((Date.now() - pageEnteredAt) / 1000))
  })
})
</script>

<style scoped>
.interest-card {
  margin-bottom: 16px;
}

.interest-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  min-height: 32px;
}

.interest-score {
  margin-left: 6px;
  color: #909399;
  font-size: 12px;
}

.interest-source {
  display: block;
  margin-top: 10px;
}

.card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.filters {
  display: flex;
  gap: 10px;
}

.pager {
  margin-top: 16px;
  justify-content: flex-end;
}

.level {
  margin-left: 16px;
}

.tag {
  margin: 0 8px 8px 0;
}

.dash {
  margin: 0 8px;
}

.agent-explain {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.level-tag {
  align-self: flex-start;
}

.explain-sub {
  font-weight: 600;
  color: #1f2d3d;
}

.agent-explain ul {
  margin: 4px 0 0;
  padding-left: 18px;
}

.agent-explain li {
  line-height: 1.7;
  color: #475669;
}

.explain-engine {
  font-size: 12px;
  color: #909399;
}
</style>
