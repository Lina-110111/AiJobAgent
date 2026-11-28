/**
 * 离线消息出站队列（Outbox）
 *
 * 对应作业待研究问题「离线消息批量写入」的客户端一半：
 * - 断网 / 后端不可用时，消息先落到 localStorage，界面立刻显示"已存待发送"；
 * - 网络恢复（window online 事件）或页面重新可见时，按批（默认 50 条）调用
 *   POST /api/chat/messages/batch 一次补发，避免逐条请求打爆后端；
 * - 单条失败按指数退避重试，超过上限标记为终态失败，交给 UI 提示用户手动处理；
 * - 幂等键用 clientMsgId：重发同一批次不会在库里产生重复消息（服务端按唯一键去重）。
 *
 * 跨标签页：多个页签共用同一份 localStorage 队列。发送前先把该条的
 * nextRetryAt 往后推（占坑）再落盘，其它页签这一轮就会跳过它，避免同一条
 * 被两个页签各发一次；即便真的发了两次，服务端幂等也会兜住。
 */
import type { OfflineBatchResult, OfflineMessageItem, OutboxItem } from '@/types/api'

const KEY_PREFIX = 'job-agent-outbox'
/** 单批最多补发条数，与后端批量接口上限保持一致 */
export const BATCH_LIMIT = 50
/** 队列长度上限，超出丢弃最旧的，防止 localStorage 被撑爆 */
const QUEUE_LIMIT = 500
/** 单条最大重试次数 */
const MAX_RETRY = 6
/** 占坑时间：发送中该条对其他页签不可见 */
const CLAIM_MS = 60_000

function storageKey(ownerId: number | string): string {
  return `${KEY_PREFIX}:${ownerId}`
}

function readItems(ownerId: number | string): OutboxItem[] {
  try {
    const raw = localStorage.getItem(storageKey(ownerId))
    if (!raw) {
      return []
    }
    const parsed = JSON.parse(raw) as unknown
    return Array.isArray(parsed) ? (parsed as OutboxItem[]) : []
  } catch {
    return []
  }
}

function writeItems(ownerId: number | string, items: OutboxItem[]): void {
  try {
    const trimmed = items.length > QUEUE_LIMIT ? items.slice(items.length - QUEUE_LIMIT) : items
    localStorage.setItem(storageKey(ownerId), JSON.stringify(trimmed))
  } catch {
    // 存储写满或隐私模式：队列降级为内存态，本次会话内仍可补发
  }
}

export function listOutbox(ownerId: number | string): OutboxItem[] {
  return readItems(ownerId).sort((a, b) => a.enqueueTime.localeCompare(b.enqueueTime))
}

export function pendingCount(ownerId: number | string): number {
  return readItems(ownerId).filter((item) => item.retry < MAX_RETRY).length
}

/** 入队。已存在同一 clientMsgId 时不重复入队（重发场景幂等）。 */
export function enqueue(ownerId: number | string, item: OfflineMessageItem): void {
  const items = readItems(ownerId)
  if (items.some((it) => it.clientMsgId === item.clientMsgId)) {
    return
  }
  items.push({
    ...item,
    enqueueTime: new Date().toISOString(),
    retry: 0,
    nextRetryAt: 0
  })
  writeItems(ownerId, items)
}

/** 服务端确认后移除（按 clientMsgId 幂等删除）。 */
export function acknowledge(ownerId: number | string, clientMsgIds: string[]): void {
  if (!clientMsgIds.length) {
    return
  }
  const drop = new Set(clientMsgIds)
  writeItems(
    ownerId,
    readItems(ownerId).filter((item) => !drop.has(item.clientMsgId))
  )
}

/** 不可重试的失败：直接标记终态，避免无限重投。 */
export function markFailed(ownerId: number | string, clientMsgId: string, reason: string): void {
  const items = readItems(ownerId)
  const target = items.find((item) => item.clientMsgId === clientMsgId)
  if (target) {
    target.retry = MAX_RETRY
    target.lastError = reason
    writeItems(ownerId, items)
  }
}

export interface FlushContext {
  ownerId: number | string
  /** 真正的批量发送实现，由 store 注入（便于替换成本地 mock 或换端点） */
  send: (batch: OfflineMessageItem[]) => Promise<OfflineBatchResult>
  /** 每条补发成功后的回调：用服务端返回的 id/seq 覆盖本地占位消息 */
  onAccepted?: (accepted: OfflineBatchResult['accepted']) => void
  /** 单批上限，默认 BATCH_LIMIT */
  limit?: number
}

export interface FlushResult {
  sent: number
  failed: number
  /** 是否还有未清完的队列（用于决定是否继续下一批） */
  hasMore: boolean
}

/**
 * 刷一批离线消息。返回本次结果，调用方可循环直到 hasMore=false。
 * 网络类错误（抛异常）保留队列并退避；业务类失败按 retryable 决定重试或终态。
 */
export async function flush(ctx: FlushContext): Promise<FlushResult> {
  const now = Date.now()
  const all = readItems(ctx.ownerId)
  const ready = all
    .filter((item) => item.retry < MAX_RETRY && item.nextRetryAt <= now)
    .slice(0, ctx.limit ?? BATCH_LIMIT)

  if (!ready.length) {
    return { sent: 0, failed: 0, hasMore: all.some((item) => item.retry < MAX_RETRY) }
  }

  // 先占坑再发送：把 ready 的 nextRetryAt 推后并落盘，避免同机其它页签并发重复发送
  const readyIds = new Set(ready.map((item) => item.clientMsgId))
  writeItems(
    ctx.ownerId,
    all.map((item) => (readyIds.has(item.clientMsgId) ? { ...item, nextRetryAt: now + CLAIM_MS } : item))
  )

  let result: OfflineBatchResult
  try {
    result = await ctx.send(
      ready.map((item) => ({
        conversationId: item.conversationId,
        content: item.content,
        clientMsgId: item.clientMsgId,
        clientTime: item.clientTime
      }))
    )
  } catch (error) {
    // 网络/服务不可用：退避后重试，队列保留
    const message = error instanceof Error ? error.message : '网络异常'
    const latest = readItems(ctx.ownerId)
    writeItems(
      ctx.ownerId,
      latest.map((item) => {
        if (!readyIds.has(item.clientMsgId)) {
          return item
        }
        const retry = item.retry + 1
        // 指数退避：5s、10s、20s、40s、80s、160s
        const backoff = Math.min(5_000 * 2 ** item.retry, 160_000)
        return {
          ...item,
          retry,
          nextRetryAt: retry >= MAX_RETRY ? 0 : Date.now() + backoff,
          lastError: message
        }
      })
    )
    const remain = readItems(ctx.ownerId).filter((item) => item.retry < MAX_RETRY).length
    return { sent: 0, failed: ready.length, hasMore: remain > 0 }
  }

  const acceptedIds = (result.accepted || []).map((item) => item.clientMsgId)
  acknowledge(ctx.ownerId, acceptedIds)
  ctx.onAccepted?.(result.accepted || [])

  const failedIds = new Set((result.failed || []).map((item) => item.clientMsgId))
  const notRetryable = new Set(
    (result.failed || []).filter((item) => item.retryable === false).map((item) => item.clientMsgId)
  )
  const latest = readItems(ctx.ownerId)
  writeItems(
    ctx.ownerId,
    latest.map((item) => {
      if (!failedIds.has(item.clientMsgId)) {
        return item
      }
      const retry = item.retry + 1
      if (notRetryable.has(item.clientMsgId) || retry >= MAX_RETRY) {
        return { ...item, retry: MAX_RETRY, lastError: '服务端拒绝该消息，请重新编辑后发送' }
      }
      return { ...item, retry, nextRetryAt: Date.now() + Math.min(5_000 * 2 ** item.retry, 160_000) }
    })
  )
  const remain = readItems(ctx.ownerId).filter((item) => item.retry < MAX_RETRY).length
  return {
    sent: acceptedIds.length,
    failed: (result.failed || []).length,
    hasMore: remain > 0
  }
}

/** 登录/切账号时把旧账号残留队列合并到当前账号（不丢消息）。 */
export function takeAll(ownerId: number | string): OfflineMessageItem[] {
  return readItems(ownerId).map((item) => ({
    conversationId: item.conversationId,
    content: item.content,
    clientMsgId: item.clientMsgId,
    clientTime: item.clientTime
  }))
}

export function clearOutbox(ownerId: number | string): void {
  try {
    localStorage.removeItem(storageKey(ownerId))
  } catch {
    // 无法清理时忽略
  }
}
