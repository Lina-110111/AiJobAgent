import { behaviorApi } from '@/api'
import type { BehaviorEventType, JobPost } from '@/types/api'

export interface TrackOptions {
  page?: string
  targetType?: string
  targetId?: number
  category?: string
  keywords?: string
  staySeconds?: number
  extra?: Record<string, unknown>
}

/**
 * 行为权重：与后端特征聚合口径保持一致（投递 > 点击 > 搜索 > 浏览 = 停留）。
 * 前端聚合"兴趣标签"时复用同一套权重。
 */
export const BEHAVIOR_WEIGHT: Record<BehaviorEventType, number> = {
  APPLY: 5,
  CLICK: 3,
  SEARCH: 2,
  VIEW: 1,
  STAY: 1
}

/** 取当前页面路径：hash 路由取 # 之后，history 路由取 pathname + search */
function currentPage(): string {
  if (window.location.hash.startsWith('#/')) {
    return window.location.hash.slice(1)
  }
  return `${window.location.pathname}${window.location.search}`
}

/**
 * 统一埋点入口：自动补充页面路径，失败静默忽略。
 * 埋点属旁路能力，任何异常都不应影响页面主流程。
 */
export function track(eventType: BehaviorEventType, options: TrackOptions = {}): void {
  const { extra, ...rest } = options
  void behaviorApi
    .report({
      ...rest,
      eventType,
      page: options.page || currentPage(),
      extra: extra ? JSON.stringify(extra) : undefined
    })
    .catch(() => undefined)
}

/** 岗位行为快捷上报：统一带上岗位 ID 与类别快照，便于后端按类别聚合 */
export function trackJob(
  eventType: BehaviorEventType,
  job: Pick<JobPost, 'id' | 'jobCategory'>,
  options: Omit<TrackOptions, 'targetType' | 'targetId' | 'category'> = {}
): void {
  track(eventType, {
    ...options,
    targetType: 'JOB',
    targetId: job.id,
    category: job.jobCategory
  })
}
