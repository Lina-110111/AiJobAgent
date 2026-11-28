<template>
  <div class="chat-page">
    <el-card shadow="never" class="chat-card">
      <div class="chat-body">
        <aside class="conv-pane">
          <div class="conv-header">
            <span class="conv-title">会话</span>
            <el-dropdown @command="onNewConversation">
              <el-button type="primary" size="small">新建</el-button>
              <template #dropdown>
                <el-dropdown-menu>
                  <el-dropdown-item command="counselor">联系辅导员</el-dropdown-item>
                  <el-dropdown-item command="group">发起群聊</el-dropdown-item>
                  <el-dropdown-item command="AI_INTERVIEW">AI 面试训练</el-dropdown-item>
                  <el-dropdown-item command="POLICY_QA">政策问答</el-dropdown-item>
                </el-dropdown-menu>
              </template>
            </el-dropdown>
          </div>

          <div class="conv-list">
            <div
              v-for="item in chat.conversations"
              :key="item.id"
              class="conv-item"
              :class="{ active: item.id === chat.activeId }"
              @click="selectConversation(item.id)"
            >
              <div class="conv-line">
                <span class="conv-name">{{ item.title }}</span>
                <span v-if="item.type === 'DIRECT'" class="online-dot" :class="{ offline: !item.online }" />
                <span v-else-if="item.type === 'GROUP'" class="conv-member-count">
                  {{ item.memberCount ? `${item.memberCount} 人` : '群聊' }}
                </span>
                <span v-else class="online-dot" />
                <el-tag size="small" :type="tagType(item.type)">{{ typeLabel(item.type) }}</el-tag>
              </div>
              <div class="conv-line">
                <span class="conv-last">{{ item.lastMessage || '暂无消息' }}</span>
                <el-badge v-if="item.unread" :value="item.unread" :max="99" />
              </div>
            </div>
            <el-empty v-if="!chat.conversations.length" description="暂无会话，点右上角「新建」" :image-size="70" />
          </div>
        </aside>

        <section class="msg-pane">
          <header class="msg-header">
            <div class="msg-title">
              <span>{{ chat.activeConversation?.title || '实时聊天' }}</span>
              <el-tag v-if="chat.activeConversation" size="small" :type="tagType(chat.activeConversation.type)">
                {{ typeLabel(chat.activeConversation.type) }}
              </el-tag>
              <el-tag
                v-if="chat.activeConversation && chat.activeConversation.type === 'DIRECT'"
                size="small"
                :type="chat.activeConversation.online ? 'success' : 'info'"
              >
                {{ chat.activeConversation.online ? '对方在线' : '对方离线' }}
              </el-tag>
              <el-button
                v-if="chat.activeConversation && chat.activeConversation.type === 'GROUP'"
                link
                type="primary"
                size="small"
                @click="openMemberDialog"
              >
                成员{{ chat.activeConversation.memberCount ? `（${chat.activeConversation.memberCount}）` : '' }}
              </el-button>
            </div>
            <div class="msg-meta">
              <el-tag size="small" :type="connectionState.type">{{ connectionState.text }}</el-tag>
              <el-tag size="small" :type="chat.syncMode === 'full' ? 'success' : 'info'" effect="plain">
                {{ chat.syncMode === 'full' ? '多端同步' : '同步降级' }}
              </el-tag>
              <el-tooltip
                v-if="chat.queuedCount"
                :content="`有 ${chat.queuedCount} 条消息因离线暂存本机，网络恢复后自动批量补发`"
              >
                <el-tag size="small" type="warning" effect="dark" @click="retryOutbox">
                  {{ chat.queuedCount }} 条待发送
                </el-tag>
              </el-tooltip>
              <span class="heartbeat">心跳 {{ heartbeatText }}</span>
              <span v-if="chat.lastSyncAt" class="heartbeat">同步 {{ syncText }}</span>
              <span v-if="chat.stats" class="stats">
                在线 {{ chat.stats.onlineCount }} · 会话 {{ chat.stats.conversationCount }} · 消息 {{ chat.stats.messageCount }}
              </span>
            </div>
          </header>

          <div ref="scrollRef" class="msg-list">
            <div v-if="chat.activeMessages.length" class="load-more">
              <el-button link type="primary" size="small" @click="loadMore">加载更早的消息</el-button>
            </div>
            <div
              v-for="message in chat.activeMessages"
              :key="message.id || message.clientMsgId"
              class="msg-row"
              :class="{ mine: message.senderId === myId, ai: message.ai }"
            >
              <div class="msg-bubble">
                <div class="msg-sender">
                  {{ message.senderName }}
                  <span v-if="message.sending" class="sending">发送中...</span>
                  <span v-else-if="message.queued" class="sending">离线待发送...</span>
                  <el-tag v-if="message.fromOtherDevice" size="small" type="info" effect="plain">其它设备</el-tag>
                </div>
                <div class="msg-content">{{ message.content }}</div>
                <div class="msg-time">{{ formatTime(message.createTime) }}</div>
              </div>
            </div>
            <el-empty
              v-if="!chat.activeMessages.length"
              :description="chat.activeId ? '还没有消息，开始聊天吧' : '选择左侧会话或新建一个会话'"
            />
          </div>

          <footer class="msg-input">
            <el-input
              v-model="draft"
              type="textarea"
              :rows="3"
              resize="none"
              maxlength="2000"
              show-word-limit
              placeholder="输入消息，Ctrl + Enter 发送"
              @keydown.ctrl.enter.prevent="send"
            />
            <div class="send-bar">
              <span class="hint">
                消息经队列落库后由 WebSocket 推送；AI 会话会自动回复
              </span>
              <el-button type="primary" :disabled="!chat.activeId || !draft.trim()" @click="send">发送</el-button>
            </div>
          </footer>
        </section>
      </div>
    </el-card>

    <el-dialog v-model="contactDialog" title="选择辅导员" width="420px">
      <el-empty v-if="!chat.contacts.length" description="暂无可用辅导员" :image-size="70" />
      <div v-for="contact in chat.contacts" :key="contact.userId" class="contact-item">
        <div>
          <span class="contact-name">{{ contact.name }}</span>
          <el-tag size="small" :type="contact.online ? 'success' : 'info'">
            {{ contact.online ? '在线' : '离线' }}
          </el-tag>
        </div>
        <el-button size="small" type="primary" @click="startDirect(contact.userId)">开始聊天</el-button>
      </div>
    </el-dialog>

    <el-dialog v-model="groupDialog" title="发起群聊" width="420px">
      <el-form label-position="top">
        <el-form-item label="群名称">
          <el-input v-model="groupName" maxlength="50" show-word-limit placeholder="请输入群名称" />
        </el-form-item>
        <el-form-item label="选择成员">
          <el-select v-model="selectedMemberIds" multiple placeholder="选择要加入群聊的成员" style="width: 100%">
            <el-option v-for="c in chat.contacts" :key="c.userId" :label="c.name" :value="c.userId" />
          </el-select>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="groupDialog = false">取消</el-button>
        <el-button
          type="primary"
          :disabled="!groupName.trim() || !selectedMemberIds.length"
          @click="createGroup"
        >
          创建
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="memberDialog" title="群成员" width="420px">
      <div v-if="isOwner" class="member-add">
        <el-select
          v-model="selectedAddMemberIds"
          multiple
          placeholder="选择要添加的成员"
          style="flex: 1"
        >
          <el-option v-for="c in availableContacts" :key="c.userId" :label="c.name" :value="c.userId" />
        </el-select>
        <el-button
          size="small"
          type="primary"
          :disabled="!selectedAddMemberIds.length"
          @click="doAddMembers"
        >
          添加
        </el-button>
      </div>
      <el-empty v-if="!activeMembers.length" description="暂未加载到成员" :image-size="70" />
      <div v-for="m in activeMembers" :key="m.userId" class="contact-item">
        <div>
          <span class="contact-name">{{ m.realName || m.username }}</span>
          <el-tag v-if="m.memberRole === 'OWNER'" size="small" type="warning">群主</el-tag>
        </div>
        <el-button
          v-if="isOwner && m.memberRole !== 'OWNER'"
          link
          type="danger"
          size="small"
          @click="doRemoveMember(m.userId)"
        >
          移除
        </el-button>
      </div>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { useChatStore } from '@/store/chat'
import { useUserStore } from '@/store/user'
import type { ChatConversationType, ChatMember } from '@/types/api'

const chat = useChatStore()
const userStore = useUserStore()
const draft = ref('')
const contactDialog = ref(false)
const groupDialog = ref(false)
const groupName = ref('')
const selectedMemberIds = ref<number[]>([])
const memberDialog = ref(false)
const selectedAddMemberIds = ref<number[]>([])
const scrollRef = ref<HTMLElement | null>(null)

const myId = computed(() => userStore.info?.id ?? 0)

const activeMembers = computed<ChatMember[]>(() =>
  chat.activeId ? chat.members[chat.activeId] ?? [] : []
)
/** 群主：从当前会话成员列表判断自己的 memberRole 是否为 OWNER（会话 VO 不返回 ownerId） */
const isOwner = computed(() =>
  activeMembers.value.some((m) => m.userId === myId.value && m.memberRole === 'OWNER')
)
/** 可选加入的成员：联系人中排除已是群成员的 */
const availableContacts = computed(() => {
  const joined = new Set(activeMembers.value.map((m) => m.userId))
  return chat.contacts.filter((c) => !joined.has(c.userId))
})

const connectionState = computed(() => {
  if (chat.connected) {
    return { text: '已连接', type: 'success' as const }
  }
  return chat.connecting
    ? { text: '重连中', type: 'warning' as const }
    : { text: '未连接', type: 'danger' as const }
})

const heartbeatText = computed(() => {
  if (!chat.lastHeartbeat) {
    return '等待中'
  }
  const seconds = Math.max(0, Math.round((Date.now() - chat.lastHeartbeat) / 1000))
  return `${seconds}s 前`
})

const syncText = computed(() => {
  if (!chat.lastSyncAt) {
    return '等待中'
  }
  const seconds = Math.max(0, Math.round((Date.now() - chat.lastSyncAt) / 1000))
  return `${seconds}s 前`
})

async function retryOutbox() {
  const sent = await chat.flushOutbox()
  if (sent > 0) {
    ElMessage.success(`已补发 ${sent} 条离线消息`)
  } else if (chat.queuedCount) {
    ElMessage.warning('仍未发送成功，将在网络恢复后自动重试')
  }
}

function typeLabel(type: ChatConversationType): string {
  if (type === 'DIRECT') return '一对一'
  if (type === 'GROUP') return '群聊'
  if (type === 'AI_INTERVIEW') return 'AI 面试'
  return '政策问答'
}

function tagType(type: ChatConversationType): 'success' | 'primary' | 'warning' | 'info' {
  if (type === 'DIRECT') return 'success'
  if (type === 'GROUP') return 'info'
  if (type === 'AI_INTERVIEW') return 'primary'
  return 'warning'
}

function formatTime(value?: string): string {
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return `${date.getMonth() + 1}-${date.getDate()} ${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`
}

async function scrollToBottom() {
  await nextTick()
  const el = scrollRef.value
  if (el) {
    el.scrollTop = el.scrollHeight
  }
}

async function selectConversation(id: number) {
  await chat.openConversation(id)
  await scrollToBottom()
}

async function send() {
  if (!draft.value.trim()) return
  const content = draft.value
  draft.value = ''
  try {
    await chat.send(content)
    await scrollToBottom()
  } catch {
    draft.value = content
    ElMessage.error('消息发送失败，请重试')
  }
}

async function loadMore() {
  if (!chat.activeId) return
  const el = scrollRef.value
  const beforeHeight = el?.scrollHeight ?? 0
  await chat.loadMore(chat.activeId)
  await nextTick()
  if (el) {
    el.scrollTop = el.scrollHeight - beforeHeight
  }
}

function resetGroupForm() {
  groupName.value = ''
  selectedMemberIds.value = []
}

async function onNewConversation(command: string) {
  if (command === 'counselor') {
    contactDialog.value = true
    return
  }
  if (command === 'group') {
    resetGroupForm()
    groupDialog.value = true
    return
  }
  const conversation = await chat.startConversation(command as ChatConversationType)
  await scrollToBottom()
  ElMessage.success(`已进入「${conversation.title}」`)
}

async function startDirect(peerId: number) {
  contactDialog.value = false
  await chat.startConversation('DIRECT', peerId)
  await scrollToBottom()
}

async function createGroup() {
  const title = groupName.value.trim()
  if (!title || !selectedMemberIds.value.length) {
    return
  }
  try {
    const conversation = await chat.startConversation('GROUP', undefined, {
      title,
      memberIds: [...selectedMemberIds.value]
    })
    groupDialog.value = false
    resetGroupForm()
    await scrollToBottom()
    ElMessage.success(`已创建群聊「${conversation.title}」`)
  } catch {
    ElMessage.error('群聊创建失败，请稍后重试')
  }
}

async function openMemberDialog() {
  if (!chat.activeId) {
    return
  }
  memberDialog.value = true
  selectedAddMemberIds.value = []
  await chat.loadMembers(chat.activeId)
}

async function doAddMembers() {
  if (!chat.activeId || !selectedAddMemberIds.value.length) {
    return
  }
  try {
    await chat.addMembers(chat.activeId, [...selectedAddMemberIds.value])
    selectedAddMemberIds.value = []
    ElMessage.success('成员已添加')
  } catch {
    ElMessage.error('添加成员失败')
  }
}

async function doRemoveMember(userId: number) {
  if (!chat.activeId) {
    return
  }
  try {
    await chat.removeMember(chat.activeId, userId)
    ElMessage.success('成员已移除')
  } catch {
    ElMessage.error('移除成员失败')
  }
}

watch(
  () => chat.activeMessages.length,
  () => {
    void scrollToBottom()
  }
)

onMounted(async () => {
  chat.connect()
  await Promise.all([chat.loadConversations(), chat.loadContacts(), chat.loadStats()])
  if (chat.conversations.length) {
    await selectConversation(chat.conversations[0].id)
  }
})
</script>

<style scoped>
.chat-page {
  height: calc(100vh - 100px);
}

.chat-card {
  height: 100%;
  border-radius: 10px;
}

.chat-card :deep(.el-card__body) {
  height: 100%;
  padding: 0;
}

.chat-body {
  display: flex;
  height: 100%;
}

.conv-pane {
  width: 280px;
  border-right: 1px solid #ebeef5;
  display: flex;
  flex-direction: column;
}

.conv-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 16px;
  border-bottom: 1px solid #ebeef5;
}

.conv-title {
  font-weight: 600;
  color: #1f2d3d;
}

.conv-list {
  flex: 1;
  overflow-y: auto;
}

.conv-item {
  padding: 12px 16px;
  border-bottom: 1px solid #f2f4f7;
  cursor: pointer;
  transition: background 0.15s;
}

.conv-item:hover {
  background: #f5f7fa;
}

.conv-item.active {
  background: #ecf5ff;
}

.conv-line {
  display: flex;
  align-items: center;
  gap: 6px;
}

.conv-line + .conv-line {
  margin-top: 6px;
}

.conv-name {
  font-weight: 600;
  color: #1f2d3d;
  flex: 1;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.conv-last {
  flex: 1;
  color: #8a94a6;
  font-size: 12px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.online-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #67c23a;
  flex-shrink: 0;
}

.online-dot.offline {
  background: #c0c4cc;
}

.msg-pane {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.msg-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 16px;
  border-bottom: 1px solid #ebeef5;
}

.msg-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-weight: 600;
  color: #1f2d3d;
}

.msg-meta {
  display: flex;
  align-items: center;
  gap: 10px;
  color: #8a94a6;
  font-size: 12px;
}

.msg-list {
  flex: 1;
  overflow-y: auto;
  padding: 16px;
  background: #f7f9fc;
}

.load-more {
  text-align: center;
  margin-bottom: 8px;
}

.msg-row {
  display: flex;
  margin-bottom: 12px;
}

.msg-row.mine {
  justify-content: flex-end;
}

.msg-bubble {
  max-width: 68%;
  background: #fff;
  border-radius: 10px;
  padding: 8px 12px;
  box-shadow: 0 1px 2px rgba(31, 45, 61, 0.08);
}

.msg-row.mine .msg-bubble {
  background: #409eff;
  color: #fff;
}

.msg-row.ai .msg-bubble {
  background: #f0f9eb;
  color: #1f2d3d;
}

.msg-sender {
  font-size: 12px;
  color: #8a94a6;
  margin-bottom: 4px;
}

.msg-row.mine .msg-sender {
  color: #d9ecff;
}

.sending {
  margin-left: 6px;
  color: #ffd04b;
}

.msg-content {
  white-space: pre-wrap;
  word-break: break-word;
  line-height: 1.6;
}

.msg-time {
  margin-top: 4px;
  font-size: 11px;
  opacity: 0.65;
  text-align: right;
}

.msg-input {
  border-top: 1px solid #ebeef5;
  padding: 12px 16px;
  background: #fff;
}

.send-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 8px;
}

.hint {
  color: #8a94a6;
  font-size: 12px;
}

.contact-item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 10px 0;
  border-bottom: 1px solid #f2f4f7;
}

.contact-name {
  margin-right: 8px;
  font-weight: 600;
}

.conv-member-count {
  font-size: 12px;
  color: #8a94a6;
  flex-shrink: 0;
}

.member-add {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}
</style>
