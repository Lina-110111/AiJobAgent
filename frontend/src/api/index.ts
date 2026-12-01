import { http } from './request'
import type {
  ChatContact,
  ChatConversation,
  ChatConversationType,
  ChatMember,
  ChatMessage,
  ChatStats,
  ChatSyncDelta,
  ClickCaptcha,
  DashboardData,
  ImageCaptcha,
  JobMatch,
  JobPost,
  JobApplication,
  HrScreenStats,
  LoginPayload,
  LoginResponse,
  MeResponse,
  OfflineBatchResult,
  OfflineMessageItem,
  PageData,
  RolePerm,
  UserInfo,
  BehaviorReportPayload,
  FeatureProfile,
  LoginLogItem,
  LogPageResult,
  LogSummary,
  OperationLogItem,
  ScheduleLogItem,
  JobSearchHit,
  InternLogSearchHit,
  SearchPage
} from '@/types/api'

/** 认证与用户档案 */
export const authApi = {
  login: (data: LoginPayload) => http.post<LoginResponse>('/auth/login', data),
  register: (data: Record<string, unknown>) => http.post<UserInfo>('/auth/register', data),
  me: () => http.get<MeResponse>('/auth/me'),
  updateProfile: (data: Record<string, unknown>) => http.put<UserInfo>('/users/me', data),
  // 短信登录
  sendSmsCode: (data: { phone: string; captchaId: string; captchaCode: string }) =>
    http.post<void>('/auth/sms/send-code', data),
  smsLogin: (data: Record<string, unknown>) => http.post<LoginResponse>('/auth/sms/login', data),
  // 邮箱登录
  sendEmailCode: (data: { email: string; captchaId: string; captchaCode: string }) =>
    http.post<void>('/auth/email/send-code', data),
  emailLogin: (data: {
    email: string
    code: string
    imageCaptchaId: string
    captchaCode: string
    clickCaptchaId: string
    clickCaptcha: number[]
  }) => http.post<LoginResponse>('/auth/email/login', data),
  // 忘记密码：手机号或邮箱收验证码后重置
  sendResetCode: (data: { account: string; captchaId: string; captchaCode: string }) =>
    http.post<{ channel: string; maskedAccount: string }>('/auth/password/send-code', data),
  resetPassword: (data: { account: string; code: string; newPassword: string }) =>
    http.post<null>('/auth/password/reset', data)
}

/** 验证码 */
export const captchaApi = {
  image: () => http.get<ImageCaptcha>('/captcha/image'),
  click: () => http.get<ClickCaptcha>('/captcha/click')
}

/** 岗位匹配与申请 */
export const jobApi = {
  list: (params: Record<string, unknown> = {}) =>
    http.get<PageData<JobPost>>('/jobs', { pageNum: 1, pageSize: 10, ...params }),
  detail: (id: number) => http.get<JobPost>(`/jobs/${id}`),
  publish: (data: Record<string, unknown>) => http.post<JobPost>('/jobs', data),
  offline: (id: number) => http.delete<null>(`/jobs/${id}`),
  match: (id: number) => http.get<JobMatch>(`/jobs/${id}/match`),
  apply: (id: number, resumeId?: number, matchScore?: number) =>
    http.post<unknown>(`/jobs/${id}/apply`, null, { resumeId, matchScore }),
  myApplications: () => http.get<Array<Record<string, unknown>>>('/jobs/my/applications'),
  /** 企业侧投递列表（需 resume:view 权限），可按 jobId 筛选 */
  applications: (params: Record<string, unknown> = {}) =>
    http.get<PageData<JobApplication>>('/jobs/applications', params),
  /** HR 投递大屏统计（后端待补；失败时面板静默降级，不弹全局错误） */
  applyStats: () => http.get<HrScreenStats>('/jobs/apply-stats', {}, { silent: true })
}

/** 就业数据看板 */
export const dashboardApi = {
  overview: () => http.get<DashboardData>('/dashboard/overview')
}

/** 全文搜索（Elasticsearch）：岗位 / 实习日志 / 联想 */
export const searchApi = {
  jobs: (params: Record<string, unknown> = {}) =>
    http.get<SearchPage<JobSearchHit>>('/search/jobs', params, { silent: true }),
  internLogs: (params: Record<string, unknown> = {}) =>
    http.get<SearchPage<InternLogSearchHit>>('/search/intern-logs', params, { silent: true }),
  suggest: (type: 'job' | 'intern', keyword: string) =>
    http.get<string[]>('/search/suggest', { type, keyword }, { silent: true })
}

/** RBAC 角色-权限矩阵（仅拥有 user:manage 权限的角色可访问） */
export const rbacApi = {
  matrix: () => http.get<RolePerm[]>('/rbac/matrix'),
  /** 保存某角色权限（全量覆盖），返回保存后的最新矩阵 */
  updatePermissions: (roleCode: string, permissionCodes: string[]) =>
    http.put<RolePerm[]>(`/rbac/roles/${encodeURIComponent(roleCode)}/permissions`, { permissionCodes }),
  /** 新增角色，返回新建的角色信息 */
  createRole: (data: { roleCode: string; roleName: string; description?: string }) =>
    http.post<RolePerm>('/rbac/roles', data),
  /** 删除无用户使用的自定义角色，返回删除后的完整矩阵 */
  deleteRole: (roleCode: string) =>
    http.delete<RolePerm[]>(`/rbac/roles/${encodeURIComponent(roleCode)}`)
}

/** 已读上报：带 seq 时服务端按游标记录已读位点，并向同账号其它设备广播已读回执 */
export const chatApi = {
  conversations: () => http.get<ChatConversation[]>('/chat/conversations'),
  createConversation: (payload: {
    type: ChatConversationType
    peerId?: number
    title?: string
    memberIds?: number[]
  }) => http.post<ChatConversation>('/chat/conversations', payload),
  messages: (id: number, params: { beforeId?: number; afterId?: number; size?: number } = {}) =>
    http.get<ChatMessage[]>(`/chat/conversations/${id}/messages`, { size: 30, ...params }),
  sendMessage: (id: number, data: { content: string; clientMsgId?: string }) =>
    http.post<{ clientMsgId: string; status: string }>(`/chat/conversations/${id}/messages`, data),
  /** 已读上报：seq 为旧版会话内游标；lastReadMessageId 为组长方案的全局消息 ID 位点，二者按后端支持情况传 */
  markRead: (id: number, opts?: { seq?: number; lastReadMessageId?: number }) =>
    http.post<null>(`/chat/conversations/${id}/read`, opts ?? {}, undefined, { silent: true }),
  /** 群成员列表 */
  members: (id: number) => http.get<ChatMember[]>(`/chat/conversations/${id}/members`, {}, { silent: true }),
  /** 添加群成员（群主/管理员） */
  addMembers: (id: number, userIds: number[]) =>
    http.post<null>(`/chat/conversations/${id}/members`, { userIds }),
  /** 移除群成员（群主/管理员） */
  removeMember: (id: number, userId: number) =>
    http.delete<null>(`/chat/conversations/${id}/members/${userId}`),
  contacts: () => http.get<ChatContact[]>('/chat/contacts'),
  online: (userId: number) => http.get<boolean>(`/chat/online/${userId}`),
  stats: () => http.get<ChatStats>('/chat/stats'),

  /**
   * 多端实时同步 · 差量拉取（兜底通道）。
   * 服务端在任一设备产生新消息/已读时广播事件，客户端只带 cursor 回查差量，
   * 不重复拉整页；cursor 落后过多时服务端回 truncated=true，客户端整表刷新。
   */
  syncDelta: (cursor: number, conversationId?: number) =>
    http.get<ChatSyncDelta>('/chat/sync/delta', { cursor, conversationId }, { silent: true }),
  /** 当前账号的服务端同步游标（进入页面时先对齐，避免冷启动全量拉） */
  syncCursor: () => http.get<{ cursor: number }>('/chat/sync/cursor', {}, { silent: true }),
  /**
   * 离线消息批量补发：断网期间的消息一次性提交，服务端逐条幂等落库。
   * silent：失败不弹全局提示，由离线队列按退避策略自行重试。
   */
  sendBatch: (items: OfflineMessageItem[]) =>
    http.post<OfflineBatchResult>('/chat/messages/batch', { messages: items }, undefined, { silent: true })
}

/** 用户行为埋点 */
export const behaviorApi = {
  /** 上报一条行为：silent 避免埋点失败弹全局错误，也不阻塞业务操作 */
  report: (data: BehaviorReportPayload) =>
    http.post<unknown>('/behaviors/report', data, undefined, { silent: true })
}

/** 实时推荐 - 用户兴趣特征（P3：Kafka 消费 → Redis 聚合） */
export const recommendApi = {
  /** 当前登录用户的兴趣画像，直接读 Redis 实时特征 */
  myFeatures: (topN = 6) => http.get<FeatureProfile>('/recommend/features/me', { topN })
}

/** 日志中心：操作日志、登录日志、定时任务执行记录与统计概览 */
export const logApi = {
  /** 操作日志分页：module/status/username/begin/end/page/size */
  operationPage: (params: Record<string, unknown> = {}) =>
    http.get<LogPageResult<OperationLogItem>>('/logs/operations', params),

  /** 登录日志分页：username/loginType/status/begin/end/page/size */
  loginPage: (params: Record<string, unknown> = {}) =>
    http.get<LogPageResult<LoginLogItem>>('/logs/login', params),

  /** 定时任务执行记录分页（P1 后端提供） */
  schedulePage: (params: Record<string, unknown> = {}) =>
    http.get<LogPageResult<ScheduleLogItem>>('/scheduler/logs', params),

  /** 最近 N 天日志统计概览 */
  summary: (days = 7) => http.get<LogSummary>('/logs/summary', { days })
}
