/** 与后端 common/api/Result 对应的统一响应结构 */
export interface ApiResult<T = unknown> {
  code: number
  message: string
  data: T
  timestamp: number
}

/** 分页结果（后端 MyBatis-Plus Page 的 records/total 字段） */
export interface PageData<T> {
  records: T[]
  total: number
  current?: number
  size?: number
}

export type RoleCode = 'STUDENT' | 'COUNSELOR' | 'HR' | 'COLLEGE_ADMIN'

export interface UserInfo {
  id: number
  username: string
  realName: string
  roleCode: RoleCode
  roleLabel: string
  phone?: string
  email?: string
  avatar?: string
  college?: string
  major?: string
  grade?: string
  education?: string
  skills?: string
  jobIntention?: string
  createTime?: string
}

export interface LoginResponse {
  token: string
  expiresIn: number
  user: UserInfo
}

/** 当前登录用户（含该用户从 RBAC 表查出来的权限码） */
export interface MeResponse {
  user: UserInfo
  permissions: string[]
}

/** 角色及其拥有的权限码（角色-权限矩阵一行） */
export interface RolePerm {
  roleCode: string
  roleName: string
  permissions: string[]
}

/** 登录请求参数（阶段4：携带两种验证码） */
export interface LoginPayload {
  username: string
  password: string
  imageCaptchaId: string
  captchaCode: string
  clickCaptchaId: string
  clickCaptcha: number[]
}

/** 图形验证码响应 */
export interface ImageCaptcha {
  captchaId: string
  image: string
}

/** 顺序点选验证码响应 */
export interface ClickCaptcha {
  captchaId: string
  images: string[]
  /** 正确点击顺序的中文名提示，每次随机生成 */
  hint?: string[]
}

export interface JobPost {
  id: number
  title: string
  companyName: string
  jobCategory?: string
  city?: string
  salaryMin?: number
  salaryMax?: number
  headcount?: number
  educationReq?: string
  description?: string
  requirement?: string
  deadline?: string
  status?: number
  createTime?: string
}

export interface JobMatch {
  jobId: number
  jobTitle: string
  companyName: string
  matchScore: number
  matchLevel: string
  matchedSkills: string[]
  missingSkills: string[]
  scoreReasons: string[]
  agentExplanation: Record<string, unknown>
}

/** 投递记录（企业侧查看） */
export interface JobApplication {
  id: number
  jobId: number
  studentId: number
  resumeId?: number
  matchScore?: number
  /** SUBMITTED 已投递 / VIEWED 已查看 / INTERVIEW 面试中 / OFFER 已录用 / REJECTED 未通过 */
  status: string
  remark?: string
  applyTime?: string
  /** 联表带出的展示字段（后端聚合时补充） */
  jobTitle?: string
  companyName?: string
  studentName?: string
}

/** Kafka `/topic/job-apply` 广播的投递事件 */
export interface ApplyEvent {
  applicationId: number
  jobId?: number
  studentName: string
  jobTitle: string
  companyName: string
  status: string
  applyTime: string
}

/** HR 投递大屏统计数据 */
export interface HrScreenStats {
  jobCount: number
  applicationCount: number
  pendingCount: number
  interviewingCount: number
  offerCount: number
  statusDistribution: Array<{ name: string; value: number }>
  jobRanking: Array<{ name: string; value: number }>
  trend: Array<{ day: string; value: number }>
  latest: ApplyEvent[]
}

/** 数据看板（就业率 / 行业分布 / 薪资分析 三大核心图表） */
export interface DashboardData {
  employmentRate: number
  industryDistribution: Array<{ name: string; value: number }>
  salaryAnalysis: Array<{ name: string; avgSalary: number; jobCount: number }>
  applicationTrend: Array<{ day: string; value: number }>
  applicationStatus: Array<{ name: string; value: number }>
  statistics: Record<string, number>
}

export interface MenuItem {
  index: string
  title: string
  icon: string
  roles: RoleCode[]
  /** 该菜单需要的权限码，为空表示只按角色判断 */
  perm?: string
}

/** 聊天会话类型：一对一 / AI 面试 / 政策问答 / 群聊 */
export type ChatConversationType = 'DIRECT' | 'AI_INTERVIEW' | 'POLICY_QA' | 'GROUP'

export interface ChatConversation {
  id: number
  type: ChatConversationType
  title: string
  peerId: number
  peerName: string
  peerRole?: string
  online: boolean
  ai: boolean
  lastMessage?: string
  lastTime?: string
  unread: number
  /** 会话最新 seq（多端同步游标），旧后端未返回时前端自动兼容 */
  seq?: number
  /** 群聊成员数（GROUP 会话返回） */
  memberCount?: number
}

/** 群成员（成员管理接口返回，字段对齐后端 4.1） */
export interface ChatMember {
  userId: number
  username?: string
  realName?: string
  /** 系统角色码，如 STUDENT / COUNSELOR */
  roleCode?: string
  /** OWNER 群主 / MEMBER 普通成员 */
  memberRole: string
  online?: boolean
}

/**
 * 已读事件（通道 /user/queue/chat-read）。
 * 一个设备标记已读后，同账号其它设备据此清掉该会话 ≤ lastReadMessageId 的未读。
 */
export interface ChatReadEvent {
  eventType?: string
  conversationId: number
  userId: number
  lastReadMessageId: number
  updateTime?: string
}

export interface ChatMessage {
  id: number
  conversationId: number
  senderId: number
  senderName: string
  receiverId: number
  content: string
  msgType: string
  clientMsgId?: string
  createTime: string
  ai: boolean
  /**
   * 会话内单调递增序号（多端同步游标）。
   * 由服务端在消息落库时分配；前端把它当作差量拉取的 cursor。
   * 旧后端未返回该字段时为 undefined，前端自动退回按消息 id 补拉的旧链路。
   */
  seq?: number
  /** 前端本地状态：发送中（还没收到服务端回执） */
  sending?: boolean
  /** 前端本地状态：已进入离线待发队列，等待网络恢复后批量补发 */
  queued?: boolean
  /** 前端本地状态：该消息由其它设备（同账号另一端）发出 */
  fromOtherDevice?: boolean
}

/** 多端同步事件类型 */
export type ChatSyncEventType = 'MESSAGE_NEW' | 'READ_RECEIPT' | 'CONV_CHANGED'

/**
 * 服务端通过 /user/queue/sync 下发的同步事件（跨设备、跨实例）。
 * 与消息推送 /user/queue/chat 分开：chat 只送消息内容，sync 只送状态变更。
 */
export interface ChatSyncEvent {
  type: ChatSyncEventType
  conversationId: number
  /** 该会话服务端最新 seq，客户端据此判断是否需要差量补拉 */
  seq?: number
  /** 事件发起设备；与本机 deviceId 相同则说明是自己发出的回声，直接忽略 */
  deviceId?: string
  /** MESSAGE_NEW 可直接携带消息体，省一次回查；不带则客户端按 cursor 补拉 */
  message?: ChatMessage
  time?: string
}

/** 已读回执（其它设备读了当前会话时，本机也要把未读清零） */
export interface ChatReadReceipt {
  conversationId: number
  /** 已读到的 seq */
  seq: number
  deviceId?: string
  time?: string
}

/** GET /chat/sync/delta 返回：按 cursor 的差量结果（多端实时同步的兜底通道） */
export interface ChatSyncDelta {
  /** 服务端处理后的最新游标，客户端持久化为下一次 cursor */
  cursor: number
  messages: ChatMessage[]
  readReceipts?: ChatReadReceipt[]
  /** 服务端在游标落后过多时可直接回传会话列表，省一次请求 */
  conversations?: ChatConversation[]
  /** 游标过旧、差量已被清理时为 true，客户端改为整表刷新 */
  truncated?: boolean
}

/** POST /chat/messages/batch 单条离线消息 */
export interface OfflineMessageItem {
  conversationId: number
  content: string
  clientMsgId: string
  /** 客户端生成时间，服务端保留原始时间用于排序展示 */
  clientTime?: string
}

/** POST /chat/messages/batch 返回：逐条回执，成功幂等返回原消息，失败给出原因 */
export interface OfflineBatchResult {
  accepted: Array<{ clientMsgId: string; id: number; seq?: number; conversationId: number }>
  failed: Array<{ clientMsgId: string; reason: string; retryable?: boolean }>
}

/** 浏览器本地离线待发队列条目（localStorage 持久化） */
export interface OutboxItem extends OfflineMessageItem {
  /** 入队时间 */
  enqueueTime: string
  /** 已重试次数，用于指数退避 */
  retry: number
  /** 下次允许重试的时间戳（毫秒） */
  nextRetryAt: number
  /** 最近一次失败原因，便于 UI 提示 */
  lastError?: string
}

export interface ChatContact {
  userId: number
  name: string
  role: string
  online: boolean
}

export interface ChatStats {
  onlineCount: number
  conversationCount: number
  messageCount: number
  onlineUsers: Array<{ userId: number; name: string; role: string }>
}

/** 埋点行为类型，与后端 user_behavior.event_type 白名单一致 */
export type BehaviorEventType = 'VIEW' | 'SEARCH' | 'APPLY' | 'CLICK' | 'STAY'

/** POST /behaviors/report 上报请求 */
export interface BehaviorReportPayload {
  eventType: BehaviorEventType
  page?: string
  targetType?: string
  targetId?: number
  category?: string
  keywords?: string
  staySeconds?: number
  extra?: string
  eventTime?: string
}

/** 行为记录（GET /behaviors/my 返回，对应 user_behavior 表） */
export interface UserBehavior {
  id: number
  userId: number
  eventType: BehaviorEventType
  targetType?: string
  targetId?: number
  category?: string
  keywords?: string
  staySeconds?: number
  /** JSON 字符串，页面路径 page 等扩展字段 */
  extra?: string
  eventTime?: string
}

/** 实时特征项：name + 累计加权分 */
export interface FeatureItem {
  name: string
  score: number
}

/** GET /recommend/features/me 返回的用户兴趣特征画像（P3 Redis 实时特征） */
export interface FeatureProfile {
  userId: number
  /** 长期兴趣：岗位类别 topN */
  topCategories: FeatureItem[]
  /** 长期兴趣：搜索关键词 topN */
  topKeywords: FeatureItem[]
  /** 滑动窗口内的类别 topN */
  recentTopCategories: FeatureItem[]
  /** 滑动窗口时长（小时） */
  windowHours: number
}

/** 后端审计日志统一分页结构 */
export interface LogPageResult<T> {
  records: T[]
  total: number
  page: number
  size: number
}

/** 操作日志记录（sys_operation_log） */
export interface OperationLogItem {
  id: number
  userId?: number
  username?: string
  roleCode?: string
  module?: string
  operation?: string
  method?: string
  requestUri?: string
  httpMethod?: string
  requestParams?: string
  clientIp?: string
  /** 1 成功 / 0 失败 */
  status: number
  errorMsg?: string
  costMs?: number
  createTime?: string
}

/** 登录日志记录（sys_login_log） */
export interface LoginLogItem {
  id: number
  userId?: number
  username?: string
  /** PASSWORD / SMS / EMAIL */
  loginType?: string
  /** 1 成功 / 0 失败 */
  status: number
  failReason?: string
  clientIp?: string
  userAgent?: string
  loginTime?: string
}

/** 定时任务执行记录（sys_schedule_log） */
export interface ScheduleLogItem {
  id: number
  taskName?: string
  cronExpr?: string
  startTime?: string
  endTime?: string
  costMs?: number
  /** SUCCESS / FAILED */
  status?: string
  message?: string
  createTime?: string
}

/** GET /logs/summary 返回的统计概览 */
export interface LogSummary {
  operations: {
    days: number
    total: number
    fail: number
    avgCostMs: number
  }
  login: {
    days: number
    total: number
    fail: number
    successUsers: number
  }
  /** 定时任务执行概览（sys_schedule_log） */
  schedule?: {
    days: number
    total: number
    fail: number
  }
}

/** 全文搜索：岗位命中项 */
export interface JobSearchHit {
  id: number
  title?: string
  companyName?: string
  city?: string
  category?: string
  salaryMin?: number
  salaryMax?: number
  educationReq?: string
  deadline?: string
  /** 高亮片段：匹配词用 em 包裹，其余内容已转义 */
  highlight?: {
    title?: string
    companyName?: string
    description?: string
  }
}

/** 全文搜索：实习日志命中项 */
export interface InternLogSearchHit {
  id: number
  applyId?: number
  studentId?: number
  weekNo?: number
  logDate?: string
  highlight?: {
    content?: string
    teacherComment?: string
  }
}

/** 全文搜索分页结果 */
export interface SearchPage<T> {
  total: number
  page: number
  size: number
  records: T[]
}
