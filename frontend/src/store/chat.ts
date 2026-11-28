import { defineStore } from 'pinia'
import { Client, type IMessage } from '@stomp/stompjs'
import { chatApi } from '@/api'
import { getToken } from '@/api/request'
import type {
  ChatContact,
  ChatConversation,
  ChatConversationType,
  ChatMember,
  ChatMessage,
  ChatReadEvent,
  ChatStats,
  ChatSyncEvent
} from '@/types/api'
import { useUserStore } from '@/store/user'
import { getDeviceId, getDeviceSessionId } from '@/utils/device'
import { createTabcast, type Tabcast } from '@/utils/tabcast'
import * as outbox from '@/utils/outbox'

/**
 * STOMP 连接地址：优先 VITE_WS_URL，否则同源 /ws（开发环境走 Vite 代理，生产环境走 Nginx）。
 *
 * 令牌为什么放查询串而不是 CONNECT 头：浏览器原生 WebSocket 不允许自定义 HTTP 请求头，
 * 而 STOMP 的 Principal（用户级队列 /user/queue/** 的投递依据）必须在 HTTP 握手阶段确定，
 * 那时 CONNECT 帧还没发出。只靠 connectHeaders 会导致连接能建立、但收不到任何定向推送。
 * connectHeaders 仍保留：Node 端客户端与部分代理场景可以直接用头。
 */
function resolveWsUrl(token: string): string {
  const base = (import.meta.env.VITE_WS_URL as string | undefined)
    || `${location.protocol === 'https:' ? 'wss' : 'ws'}://${location.host}/ws`
  const sep = base.includes('?') ? '&' : '?'
  return token ? `${base}${sep}token=${encodeURIComponent(token)}` : base
}

/** 同机跨标签页广播通道名 */
const TAB_CHANNEL = 'job-agent-chat'

let client: Client | null = null
let heartbeatTimer: ReturnType<typeof setInterval> | null = null
let statsTimer: ReturnType<typeof setInterval> | null = null
let flushTimer: ReturnType<typeof setInterval> | null = null
let everConnected = false
let tabcast: Tabcast<TabBroadcastPayload> | null = null
/** 监听网络恢复/页面重新可见，用于触发离线补发与差量同步 */
let lifecycleBound = false
/** 服务端同步接口是否可用（首次 404/405 后置 false，退回旧链路，不打扰用户） */
let syncApiAvailable = true

interface TabBroadcastPayload extends ChatSyncEvent {
  /** 本机会话标识：其它标签页据此忽略自己发的回声 */
  from: string
}

interface ChatState {
  connected: boolean
  connecting: boolean
  socketError: string
  lastHeartbeat: number
  conversations: ChatConversation[]
  activeId: number | null
  messages: Record<number, ChatMessage[]>
  /** 群成员缓存：conversationId -> 成员列表 */
  members: Record<number, ChatMember[]>
  contacts: ChatContact[]
  stats: ChatStats | null
  /** 本机设备标识（展示用，也用于其它组件判断回声） */
  deviceId: string
  /** 账号级同步游标：上次同步到的服务端 seq，冷启动时带上做差量 */
  cursor: number
  /** 各会话已知的最大 seq，用于判断"是否有更新"以及已读位点 */
  seqByConversation: Record<number, number>
  /** 离线待发队列中的条数（界面提示"X 条消息待发送"） */
  queuedCount: number
  /** 最近一次同步时间，用于界面展示同步状态 */
  lastSyncAt: number
  /** 多端同步降级说明：非空表示服务端未提供同步接口，走的是旧的重连补拉链路 */
  syncMode: 'full' | 'legacy'
}

export const useChatStore = defineStore('chat', {
  state: (): ChatState => ({
    connected: false,
    connecting: false,
    socketError: '',
    lastHeartbeat: 0,
    conversations: [],
    activeId: null,
    messages: {},
    members: {},
    contacts: [],
    stats: null,
    deviceId: getDeviceId(),
    cursor: 0,
    seqByConversation: {},
    queuedCount: 0,
    lastSyncAt: 0,
    syncMode: 'full'
  }),
  getters: {
    activeConversation: (state): ChatConversation | undefined =>
      state.conversations.find((item) => item.id === state.activeId),
    activeMessages: (state): ChatMessage[] =>
      state.activeId ? state.messages[state.activeId] ?? [] : [],
    totalUnread: (state): number => state.conversations.reduce((sum, item) => sum + item.unread, 0)
  },
  actions: {
    /** 建立 STOMP 连接：JWT 放在 CONNECT 头里，依赖 stompjs 自动重连 */
    connect() {
      const token = getToken()
      if (!token || client) {
        return
      }
      this.connecting = true
      this.socketError = ''
      this.bindLifecycle()
      this.bindTabcast()
      this.refreshQueuedCount()
      client = new Client({
        brokerURL: resolveWsUrl(token),
        connectHeaders: {
          Authorization: `Bearer ${token}`,
          'X-Device-Id': this.deviceId,
          'X-Device-Session': getDeviceSessionId()
        },
        reconnectDelay: 4000,
        heartbeatIncoming: 10000,
        heartbeatOutgoing: 10000,
        onConnect: () => {
          this.connected = true
          this.connecting = false
          this.lastHeartbeat = Date.now()
          client?.subscribe('/user/queue/chat', (frame: IMessage) => this.handleIncoming(frame))
          // 多端同步通道：新消息事件、其它设备的已读回执、会话结构变更
          client?.subscribe('/user/queue/sync', (frame: IMessage) => this.handleSyncFrame(frame))
          // 已读事件独立通道（组长方案）：同账号其它设备标记已读后同步清红点
          client?.subscribe('/user/queue/chat-read', (frame: IMessage) => this.handleReadFrame(frame))
          client?.subscribe('/user/queue/pong', () => {
            this.lastHeartbeat = Date.now()
          })
          this.startHeartbeat()
          if (everConnected) {
            // 断线重连：按游标补差量 + 重新拉会话列表 + 补发离线队列
            void this.resync()
          } else {
            // 首次连接：先对齐服务端游标，避免把历史消息当新消息重复提示
            void this.alignCursor()
          }
          everConnected = true
          void this.flushOutbox()
        },
        onWebSocketClose: () => {
          this.connected = false
          this.connecting = true
          this.stopHeartbeat()
        },
        onStompError: (frame) => {
          this.connected = false
          this.socketError = frame.headers['message'] || 'WebSocket 连接异常'
        }
      })
      client.activate()
    },
    disconnect() {
      this.stopHeartbeat()
      this.stopOutboxTimer()
      this.connected = false
      this.connecting = false
      if (tabcast) {
        tabcast.close()
        tabcast = null
      }
      if (client) {
        void client.deactivate()
        client = null
      }
      everConnected = false
    },

    /**
     * 生命周期绑定：
     * - online 事件：网络恢复立刻补发离线队列并按游标补差量；
     * - visibilitychange：手机切后台再回来 / 标签页重新可见时做一次静默同步。
     */
    bindLifecycle() {
      if (lifecycleBound) {
        return
      }
      lifecycleBound = true
      window.addEventListener('online', () => {
        void this.flushOutbox()
        void this.resync()
      })
      document.addEventListener('visibilitychange', () => {
        if (document.visibilityState === 'visible') {
          void this.silentSync()
          void this.flushOutbox()
        }
      })
    },

    /** 同机其它标签页已收到服务端推送，本机直接复用，不再重复请求 */
    bindTabcast() {
      if (tabcast) {
        return
      }
      tabcast = createTabcast<TabBroadcastPayload>(TAB_CHANNEL, (payload) => {
        if (!payload || payload.from === getDeviceSessionId()) {
          return
        }
        // 其它标签页转发的同一事件：按同样规则合并，但不再二次转发，避免环路
        this.applySyncEvent(payload, false)
      })
    },

    /** 应用层心跳：刷新后端 Redis 在线状态（协议层心跳由 stompjs 自动发送） */
    startHeartbeat() {
      this.stopHeartbeat()
      const beat = () =>
        client?.publish({
          destination: '/app/chat/heartbeat',
          body: JSON.stringify({ deviceId: this.deviceId }),
          headers: { 'X-Device-Id': this.deviceId }
        })
      beat()
      heartbeatTimer = setInterval(beat, 20000)
      statsTimer = setInterval(() => {
        void this.loadStats()
      }, 30000)
      // 离线队列兜底轮询：网络事件缺失（如断网但未触发 offline）时也能自动补发
      this.startOutboxTimer()
    },
    stopHeartbeat() {
      if (heartbeatTimer) {
        clearInterval(heartbeatTimer)
        heartbeatTimer = null
      }
      if (statsTimer) {
        clearInterval(statsTimer)
        statsTimer = null
      }
    },
    startOutboxTimer() {
      this.stopOutboxTimer()
      flushTimer = setInterval(() => {
        if (outbox.pendingCount(this.ownerKey())) {
          void this.flushOutbox()
        }
      }, 15000)
    },
    stopOutboxTimer() {
      if (flushTimer) {
        clearInterval(flushTimer)
        flushTimer = null
      }
    },

    /** 队列按登录用户隔离，避免切换账号后把上一个人的消息发出去 */
    ownerKey(): string {
      const userStore = useUserStore()
      return String(userStore.info?.id ?? 'anonymous')
    },

    async loadConversations() {
      this.conversations = await chatApi.conversations()
      this.conversations.forEach((item) => {
        const known = this.seqByConversation[item.id] ?? 0
        const server = typeof item.seq === 'number' ? item.seq : known
        this.seqByConversation[item.id] = Math.max(known, server)
      })
    },
    async loadContacts() {
      this.contacts = await chatApi.contacts()
    },
    /** 拉取群成员（成员接口未就绪时静默降级为空列表） */
    async loadMembers(id: number) {
      try {
        this.members[id] = await chatApi.members(id)
      } catch {
        this.members[id] = []
      }
    },
    async addMembers(id: number, userIds: number[]) {
      await chatApi.addMembers(id, userIds)
      await this.loadMembers(id)
    },
    async removeMember(id: number, userId: number) {
      await chatApi.removeMember(id, userId)
      await this.loadMembers(id)
    },
    async loadStats() {
      try {
        this.stats = await chatApi.stats()
      } catch {
        // 统计失败不影响聊天主流程
      }
    },
    /** 打开会话：拉最近一页消息并标记已读 */
    async openConversation(id: number) {
      this.activeId = id
      const list = await chatApi.messages(id, { size: 30 })
      this.messages[id] = list
      this.recordSeq(id, list)
      await this.markRead(id)
    },
    /** 上滑加载更早的消息 */
    async loadMore(id: number) {
      const list = this.messages[id] ?? []
      const first = list[0]
      if (!first) {
        return
      }
      const older = await chatApi.messages(id, { beforeId: first.id, size: 30 })
      this.messages[id] = [...older, ...list]
    },
    async markRead(id: number) {
      const conversation = this.conversations.find((item) => item.id === id)
      if (conversation?.unread) {
        conversation.unread = 0
      }
      const list = this.messages[id] ?? []
      const last = list[list.length - 1]
      // seq：旧版会话内游标；lastReadMessageId：组长方案的全局消息 ID 位点
      const seq = this.seqByConversation[id]
      try {
        await chatApi.markRead(id, {
          seq: typeof seq === 'number' && seq > 0 ? seq : undefined,
          lastReadMessageId: last && last.id > 0 ? last.id : undefined
        })
      } catch {
        // 已读标记失败不阻断聊天
      }
    },
    /**
     * 发送消息：
     * 1) 本地先插入"发送中"占位；
     * 2) 网络可用 → 调接口入队，回执通过 WebSocket 覆盖；
     * 3) 网络不可用或接口失败 → 落离线队列（localStorage），界面显示"待发送"，
     *    由 flushOutbox 在网络恢复/定时轮询时批量补发。
     */
    async send(content: string) {
      const id = this.activeId
      const text = content.trim()
      if (!id || !text) {
        return
      }
      const userStore = useUserStore()
      const clientMsgId = `c-${Date.now()}-${Math.random().toString(16).slice(2)}`
      const optimistic: ChatMessage = {
        id: 0,
        conversationId: id,
        senderId: userStore.info?.id ?? 0,
        senderName: userStore.realName || '我',
        receiverId: 0,
        content: text,
        msgType: 'TEXT',
        clientMsgId,
        createTime: new Date().toISOString(),
        ai: false,
        sending: true
      }
      this.mergeMessage(optimistic)

      if (typeof navigator !== 'undefined' && navigator.onLine === false) {
        this.enqueueOffline(id, text, clientMsgId, optimistic.createTime)
        return
      }

      try {
        await chatApi.sendMessage(id, { content: text, clientMsgId })
      } catch (error) {
        // 网络类失败进离线队列；业务类失败（如会话已删除）也入队，由服务端逐条判定
        this.enqueueOffline(id, text, clientMsgId, optimistic.createTime)
        if (this.isNetworkError(error)) {
          return
        }
        // 非网络错误：留给离线队列重试，同时把占位消息标为待发送态
        const list = this.messages[id] ?? []
        const target = list.find((item) => item.clientMsgId === clientMsgId)
        if (target) {
          target.queued = true
          target.sending = false
        }
      }
    },
    /** 写入离线待发队列并刷新计数 */
    enqueueOffline(conversationId: number, content: string, clientMsgId: string, clientTime: string) {
      outbox.enqueue(this.ownerKey(), { conversationId, content, clientMsgId, clientTime })
      const list = this.messages[conversationId] ?? []
      const target = list.find((item) => item.clientMsgId === clientMsgId)
      if (target) {
        target.sending = false
        target.queued = true
      }
      this.refreshQueuedCount()
    },
    isNetworkError(error: unknown): boolean {
      const err = error as { code?: string; message?: string; response?: unknown }
      if (!err) {
        return true
      }
      if (err.response) {
        return false
      }
      const message = err.message || ''
      return /network|Network|timeout|ERR_INTERNET|ERR_CONNECTION|Failed to fetch|离线/i.test(message)
    },
    refreshQueuedCount() {
      this.queuedCount = outbox.pendingCount(this.ownerKey())
    },
    /**
     * 批量补发离线消息（对应作业「离线消息批量写入」客户端侧）。
     * 一次最多 50 条，循环直到队列清空或本轮无进展。
     */
    async flushOutbox() {
      const owner = this.ownerKey()
      let sent = 0
      let rounds = 0
      try {
        while (rounds < 10) {
          rounds += 1
          const result = await outbox.flush({
            ownerId: owner,
            send: (items) => chatApi.sendBatch(items),
            onAccepted: (accepted) => {
              accepted.forEach((item) => {
                const list = this.messages[item.conversationId] ?? []
                const target = list.find(
                  (message) => message.clientMsgId && message.clientMsgId === item.clientMsgId
                )
                if (target) {
                  target.id = item.id
                  if (typeof item.seq === 'number') {
                    target.seq = item.seq
                    this.seqByConversation[item.conversationId] = Math.max(
                      this.seqByConversation[item.conversationId] ?? 0,
                      item.seq
                    )
                  }
                  target.sending = false
                  target.queued = false
                }
              })
            }
          })
          sent += result.sent
          if (!result.hasMore || (result.sent === 0 && result.failed === 0)) {
            break
          }
        }
      } finally {
        this.refreshQueuedCount()
        if (sent > 0) {
          this.lastSyncAt = Date.now()
        }
      }
      return sent
    },
    /** 新建或复用会话：DIRECT 需要 peerId；GROUP 需要 title + memberIds；AI 会话由后端按类型固定一个 */
    async startConversation(
      type: ChatConversationType,
      peerId?: number,
      options?: { title?: string; memberIds?: number[] }
    ) {
      const conversation = await chatApi.createConversation({
        type,
        peerId,
        title: options?.title,
        memberIds: options?.memberIds
      })
      await this.loadConversations()
      await this.openConversation(conversation.id)
      return conversation
    },
    /** 处理消息推送：按 id / clientMsgId 去重后合并 */
    handleIncoming(frame: IMessage) {
      try {
        const message = JSON.parse(frame.body) as ChatMessage
        this.mergeMessage(message)
        this.relayToTabs({ type: 'MESSAGE_NEW', conversationId: message.conversationId, message })
      } catch {
        // 非 JSON 帧忽略
      }
    },

    /**
     * 处理多端同步事件（服务端跨设备/跨实例广播落到本连接的 /user/queue/sync）。
     * 收到后：本机按事件类型处理，并转发给同机其它标签页。
     */
    handleSyncFrame(frame: IMessage) {
      try {
        const event = JSON.parse(frame.body) as ChatSyncEvent
        // forward=true：由 applySyncEvent 内部统一转发给同机其它标签页
        this.applySyncEvent(event, true)
      } catch {
        // 非 JSON 帧忽略
      }
    },

    /** 已读事件（/user/queue/chat-read）：同账号其它设备已读，本端同步清红点 */
    handleReadFrame(frame: IMessage) {
      try {
        const event = JSON.parse(frame.body) as ChatReadEvent
        if (!event || typeof event.conversationId !== 'number') {
          return
        }
        const conversation = this.conversations.find((item) => item.id === event.conversationId)
        if (conversation) {
          conversation.unread = 0
        }
        this.lastSyncAt = Date.now()
      } catch {
        // 非 JSON 帧忽略
      }
    },
    relayToTabs(event: ChatSyncEvent) {
      tabcast?.post({ ...event, from: getDeviceSessionId() } as TabBroadcastPayload)
    },
    applySyncEvent(event: ChatSyncEvent, forward: boolean) {
      if (!event || typeof event.conversationId !== 'number') {
        return
      }
      // 回声过滤：自己（同设备其它页签也算同设备）发出的事件不再处理一次
      if (event.deviceId && event.deviceId === this.deviceId) {
        // 自己的其它标签页已把消息推给自己了，仍需保证本标签页消息一致
        if (event.message) {
          this.mergeMessage(event.message)
        }
        return
      }
      this.lastSyncAt = Date.now()
      if (typeof event.seq === 'number') {
        this.seqByConversation[event.conversationId] = Math.max(
          this.seqByConversation[event.conversationId] ?? 0,
          event.seq
        )
        this.cursor = Math.max(this.cursor, event.seq)
      }

      switch (event.type) {
        case 'MESSAGE_NEW':
          if (event.message) {
            // 带消息体：直接合并，省一次回查
            event.message.fromOtherDevice = event.message.senderId === (useUserStore().info?.id ?? 0)
            this.mergeMessage(event.message)
          } else {
            // 只带游标：走差量拉取，避免广播大消息体
            void this.pullDelta(event.conversationId)
          }
          break
        case 'READ_RECEIPT': {
          // 其它设备已读：本端未读清零，会话红点同步消失
          const conversation = this.conversations.find((item) => item.id === event.conversationId)
          if (conversation) {
            conversation.unread = 0
          }
          break
        }
        case 'CONV_CHANGED':
        default:
          void this.loadConversations()
          break
      }
      if (forward) {
        // 服务端推来的事件转发给同机其它标签页；标签页转发的不再回贴，防止广播风暴
        this.relayToTabs(event)
      }
    },

    /** 按会话游标做一次差量补拉 */
    async pullDelta(conversationId: number) {
      if (!syncApiAvailable) {
        await this.resyncConversation(conversationId)
        return
      }
      const cursor = this.seqByConversation[conversationId] ?? 0
      try {
        const delta = await chatApi.syncDelta(cursor, conversationId)
        this.cursor = Math.max(this.cursor, delta.cursor ?? 0)
        this.lastSyncAt = Date.now()
        if (delta.truncated) {
          // 游标过旧、差量已清理：整会话刷新
          await this.resyncConversation(conversationId)
          return
        }
        ;(delta.messages ?? []).forEach((message) => this.mergeMessage(message))
        this.recordSeq(conversationId, delta.messages ?? [])
        ;(delta.readReceipts ?? []).forEach((receipt) => {
          const conversation = this.conversations.find((item) => item.id === receipt.conversationId)
          if (conversation) {
            conversation.unread = 0
          }
        })
        if (delta.conversations?.length) {
          this.conversations = delta.conversations
        }
      } catch {
        syncApiAvailable = false
        this.syncMode = 'legacy'
        await this.resyncConversation(conversationId)
      }
    },
    /** 服务端游标对齐：冷启动时把 cursor 拉到最新，避免历史消息被当成新消息 */
    async alignCursor() {
      if (!syncApiAvailable) {
        return
      }
      try {
        const res = await chatApi.syncCursor()
        this.cursor = res?.cursor ?? this.cursor
        this.lastSyncAt = Date.now()
      } catch {
        syncApiAvailable = false
        this.syncMode = 'legacy'
      }
    },
    /** 静默同步：页面重新可见时按全局游标补一次差量 */
    async silentSync() {
      if (!syncApiAvailable) {
        await this.loadConversations()
        return
      }
      try {
        const delta = await chatApi.syncDelta(this.cursor)
        this.cursor = Math.max(this.cursor, delta.cursor ?? 0)
        this.lastSyncAt = Date.now()
        if (delta.truncated) {
          await Promise.all([this.loadConversations(), this.resyncActive()])
          return
        }
        ;(delta.messages ?? []).forEach((message) => this.mergeMessage(message))
        ;(delta.readReceipts ?? []).forEach((receipt) => {
          const conversation = this.conversations.find((item) => item.id === receipt.conversationId)
          if (conversation) {
            conversation.unread = 0
          }
        })
      } catch {
        syncApiAvailable = false
        this.syncMode = 'legacy'
      }
    },
    recordSeq(conversationId: number, list: ChatMessage[]) {
      list.forEach((message) => {
        if (typeof message.seq === 'number') {
          this.seqByConversation[conversationId] = Math.max(
            this.seqByConversation[conversationId] ?? 0,
            message.seq
          )
        }
      })
    },
    mergeMessage(message: ChatMessage) {
      const list = this.messages[message.conversationId] ?? []
      const index = list.findIndex(
        (item) => item.id === message.id || (message.clientMsgId && item.clientMsgId === message.clientMsgId)
      )
      if (index >= 0) {
        list[index] = { ...list[index], ...message, sending: false, queued: false }
      } else {
        list.push(message)
      }
      list.sort((a, b) => a.id - b.id)
      this.messages[message.conversationId] = list
      if (typeof message.seq === 'number') {
        this.seqByConversation[message.conversationId] = Math.max(
          this.seqByConversation[message.conversationId] ?? 0,
          message.seq
        )
      }

      const conversation = this.conversations.find((item) => item.id === message.conversationId)
      if (conversation) {
        conversation.lastMessage = message.content
        conversation.lastTime = message.createTime
        if (this.activeId === conversation.id) {
          void this.markRead(conversation.id)
        } else if (!message.ai) {
          conversation.unread += 1
        }
      } else {
        void this.loadConversations()
      }
    },
    /** 单个会话重拉（无 seq 差量能力时的兜底链路）：返回满一页则继续翻页，直到追平 */
    async resyncConversation(id: number) {
      const PAGE = 100
      let afterId: number | undefined
      const list = this.messages[id] ?? []
      const localLast = list[list.length - 1]
      if (localLast && localLast.id > 0) {
        afterId = localLast.id
      }
      let rounds = 0
      while (rounds < 20) {
        rounds += 1
        const missed = await chatApi.messages(id, { afterId, size: PAGE })
        if (!missed.length) {
          break
        }
        missed.forEach((item) => this.mergeMessage(item))
        this.recordSeq(id, missed)
        const lastId = missed[missed.length - 1].id
        // 不足一页，或游标没有前进，说明已追平
        if (missed.length < PAGE || lastId === afterId) {
          break
        }
        afterId = lastId
      }
    },
    async resyncActive() {
      const id = this.activeId
      if (id) {
        await this.resyncConversation(id)
      }
    },
    /** 断线重连后的补偿：刷新会话 + 按游标补差量 + 补发离线队列 */
    async resync() {
      await this.loadConversations()
      const id = this.activeId
      if (!id) {
        return
      }
      if (syncApiAvailable) {
        await this.pullDelta(id)
      } else {
        await this.resyncConversation(id)
      }
      void this.flushOutbox()
    }
  }
})
