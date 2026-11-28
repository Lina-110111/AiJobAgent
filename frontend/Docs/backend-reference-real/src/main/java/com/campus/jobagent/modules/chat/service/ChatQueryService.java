package com.campus.jobagent.modules.chat.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.jobagent.common.api.ResultCode;
import com.campus.jobagent.common.exception.BizException;
import com.campus.jobagent.modules.chat.dto.ChatConversationVO;
import com.campus.jobagent.modules.chat.dto.ChatDtos;
import com.campus.jobagent.modules.chat.entity.ChatConversation;
import com.campus.jobagent.modules.chat.entity.ChatMessage;
import com.campus.jobagent.modules.chat.mapper.ChatConversationMapper;
import com.campus.jobagent.modules.chat.mapper.ChatMessageMapper;
import com.campus.jobagent.modules.chat.mapper.ChatReadReceiptMapper;
import com.campus.jobagent.modules.chat.sync.ChatBroadcast;
import com.campus.jobagent.modules.user.entity.SysUser;
import com.campus.jobagent.modules.user.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * 聊天读路径 + 已读位点。
 *
 * <p>游标语义（与前端 src/store/chat.ts 对齐，两种模式不互换）：
 * 会话模式 cursor = 会话内 seq（走 uk_conv_seq 索引）；
 * 账号模式 cursor = 消息全局 id（冷启动粗对齐，防止把历史消息当新消息提示）。
 */
@Service
@RequiredArgsConstructor
public class ChatQueryService {

    private static final int DELTA_LIMIT = 200;
    private static final int DELTA_CONV_LIMIT = 50;

    private final ChatConversationMapper conversationMapper;
    private final ChatMessageMapper messageMapper;
    private final ChatReadReceiptMapper readReceiptMapper;
    private final ChatSeqAllocator seqAllocator;
    private final ChatOnlineRegistry onlineRegistry;
    private final ChatBroadcast.Publisher publisher;
    private final SysUserMapper sysUserMapper;

    /** 会话列表：unread 由位点推导，peer 在线态查在线注册表 */
    public List<ChatConversationVO> listConversations(Long userId) {
        List<ChatConversationVO> list = conversationMapper.selectConversationList(userId);
        Set<Long> online = onlineRegistry.onlineUserIds();
        list.forEach(vo -> {
            if (Boolean.TRUE.equals(vo.getAi())) {
                vo.setOnline(true);
            } else {
                vo.setOnline(vo.getPeerId() != null && online.contains(vo.getPeerId()));
            }
        });
        return list;
    }

    /**
     * 新建或复用会话（幂等）：
     * DIRECT 按成员对复用既有会话（同一对人只留一个会话）；AI 会话按类型全局唯一。
     */
    @Transactional(rollbackFor = Exception.class)
    public ChatConversationVO createOrReuse(Long userId, String type, Long peerId) {
        ChatConversation conversation;
        switch (type == null ? "DIRECT" : type) {
            case "AI_INTERVIEW", "POLICY_QA" -> conversation = ensureAiConversation(type);
            default -> conversation = ensureDirectConversation(userId, peerId);
        }
        conversationMapper.insertMemberIgnore(conversation.getId(), userId);
        if (peerId != null && !Boolean.TRUE.equals(conversation.getAi())) {
            conversationMapper.insertMemberIgnore(conversation.getId(), peerId);
        }
        return listConversations(userId).stream()
                .filter(vo -> vo.getId().equals(conversation.getId()))
                .findFirst()
                .orElseThrow(() -> BizException.of(ResultCode.SYSTEM_ERROR, "会话创建异常"));
    }

    /** 消息分页：beforeSeq / afterId / beforeId / 默认最近一页 */
    public List<ChatMessage> pageMessages(Long userId, Long conversationId, ChatDtos.MessageQuery query) {
        requireMember(conversationId, userId);
        int size = clampSize(query.getSize());
        if (query.getBeforeSeq() != null) {
            List<ChatMessage> page = messageMapper.selectBeforeSeq(conversationId, query.getBeforeSeq(), size);
            Collections.reverse(page);
            return page;
        }
        if (query.getAfterId() != null) {
            return messageMapper.selectAfterId(conversationId, query.getAfterId(), size);
        }
        if (query.getBeforeId() != null) {
            // 旧前端按全局 id 上滑：先定位该行的 seq，再按 seq 往前取
            ChatMessage anchor = messageMapper.selectById(query.getBeforeId());
            long beforeSeq = anchor != null && conversationId.equals(anchor.getConversationId())
                    ? anchor.getSeq()
                    : seqAllocator.currentMaxSeq(conversationId) + 1;
            List<ChatMessage> page = messageMapper.selectBeforeSeq(conversationId, beforeSeq, size);
            Collections.reverse(page);
            return page;
        }
        List<ChatMessage> page = messageMapper.selectLatestPage(conversationId, size);
        Collections.reverse(page);
        return page;
    }

    /** GET /chat/sync/cursor：冷启动对齐（全局消息 id 最大值，账号模式游标语义） */
    public long accountCursor() {
        ChatMessage last = messageMapper.selectOne(
                new LambdaQueryWrapper<ChatMessage>().orderByDesc(ChatMessage::getId).last("LIMIT 1"));
        return last == null ? 0L : last.getId();
    }

    /**
     * GET /chat/sync/delta。
     * 会话模式：seq 游标增量；账号模式：全局 id 游标增量（跨会话合并，上限 200）。
     */
    public ChatDtos.DeltaVO delta(Long userId, long cursor, Long conversationId) {
        ChatDtos.DeltaVO vo = new ChatDtos.DeltaVO();
        vo.setMessages(new ArrayList<>());
        vo.setReadReceipts(new ArrayList<>());
        vo.setCursor(cursor);

        if (conversationId != null) {
            requireMember(conversationId, userId);
            List<ChatMessage> messages = messageMapper.selectDelta(conversationId, cursor, DELTA_LIMIT);
            vo.setMessages(messages);
            if (!messages.isEmpty()) {
                vo.setCursor(messages.get(messages.size() - 1).getSeq());
            }
            return vo;
        }

        List<Long> conversationIds = conversationMapper.selectConversationIds(userId);
        if (conversationIds.isEmpty()) {
            return vo;
        }
        if (conversationIds.size() > DELTA_CONV_LIMIT) {
            // 重度用户只回最近 50 个会话（按会话 id 倒序近似活跃度），其余置 truncated 让客户端整表刷新
            vo.setTruncated(true);
            conversationIds = conversationIds.stream()
                    .sorted(Comparator.reverseOrder())
                    .limit(DELTA_CONV_LIMIT)
                    .toList();
        }
        long maxId = cursor;
        List<ChatMessage> merged = new ArrayList<>();
        for (Long convId : conversationIds) {
            List<ChatMessage> part = messageMapper.selectAfterId(convId, cursor, DELTA_LIMIT);
            merged.addAll(part);
            if (!part.isEmpty()) {
                maxId = Math.max(maxId, part.get(part.size() - 1).getId());
            }
        }
        merged.sort(Comparator.comparing(ChatMessage::getId));
        if (merged.size() > DELTA_LIMIT) {
            vo.setTruncated(true);
            merged = new ArrayList<>(merged.subList(merged.size() - DELTA_LIMIT, merged.size()));
        }
        vo.setMessages(merged);
        vo.setCursor(maxId);
        return vo;
    }

    /** 已读上报：GREATEST 合并位点 + 广播给自己的其它设备（红点多端一致） */
    public void markRead(Long userId, Long conversationId, Long seq, String deviceId) {
        requireMember(conversationId, userId);
        long readSeq = (seq == null || seq <= 0)
                ? seqAllocator.currentMaxSeq(conversationId)
                : seq;
        readReceiptMapper.upsertReadSeq(userId, conversationId, readSeq);
        // 目标只有本人：广播给自己的其它设备；不外泄给消息对方（项目无"对方已读"功能）
        publisher.publish(
                ChatBroadcast.ChatSyncEvent.readReceipt(conversationId, readSeq, deviceId),
                List.of(userId),
                false);
    }

    /** GET /chat/contacts：辅导员联系人列表（前端"联系辅导员"场景） */
    public List<ChatDtos.ContactVO> contacts(Long userId) {
        List<SysUser> counselors = sysUserMapper.selectList(
                new LambdaQueryWrapper<SysUser>()
                        .eq(SysUser::getRoleCode, "COUNSELOR")
                        .eq(SysUser::getStatus, 1));
        Set<Long> online = onlineRegistry.onlineUserIds();
        List<ChatDtos.ContactVO> result = new ArrayList<>();
        for (SysUser counselor : counselors) {
            if (counselor.getId().equals(userId)) {
                continue;
            }
            ChatDtos.ContactVO vo = new ChatDtos.ContactVO();
            vo.setUserId(counselor.getId());
            vo.setName(counselor.getRealName());
            vo.setRole(counselor.getRoleCode());
            vo.setOnline(online.contains(counselor.getId()));
            result.add(vo);
        }
        return result;
    }

    public boolean isOnline(Long targetUserId) {
        return onlineRegistry.isOnline(targetUserId);
    }

    public ChatDtos.StatsVO stats() {
        ChatDtos.StatsVO vo = new ChatDtos.StatsVO();
        Set<Long> online = onlineRegistry.onlineUserIds();
        vo.setOnlineCount(online.size());
        vo.setConversationCount(conversationMapper.selectCount(null));
        vo.setMessageCount(messageMapper.selectCount(null));
        List<ChatDtos.ContactVO> users = new ArrayList<>();
        if (!online.isEmpty()) {
            for (SysUser user : sysUserMapper.selectBatchIds(online)) {
                ChatDtos.ContactVO item = new ChatDtos.ContactVO();
                item.setUserId(user.getId());
                item.setName(user.getRealName());
                item.setRole(user.getRoleCode());
                item.setOnline(true);
                users.add(item);
            }
        }
        vo.setOnlineUsers(users);
        return vo;
    }

    // ---- 私有 ----

    private ChatConversation ensureDirectConversation(Long userId, Long peerId) {
        if (peerId == null || peerId.equals(userId)) {
            throw BizException.of(ResultCode.PARAM_INVALID, "DIRECT 会话需要有效的对方用户");
        }
        List<Long> mine = conversationMapper.selectConversationIds(userId);
        for (Long convId : mine) {
            List<Long> members = conversationMapper.selectMemberIds(convId);
            if (members.size() == 2 && members.contains(peerId)) {
                ChatConversation exist = conversationMapper.selectById(convId);
                if (exist != null && "DIRECT".equals(exist.getType())) {
                    return exist;
                }
            }
        }
        ChatConversation conversation = new ChatConversation();
        conversation.setType("DIRECT");
        SysUser peer = sysUserMapper.selectById(peerId);
        conversation.setTitle(peer != null ? peer.getRealName() : "会话");
        conversation.setAi(false);
        conversation.setLatestSeq(0L);
        conversationMapper.insert(conversation);
        conversationMapper.insertMemberIgnore(conversation.getId(), peerId);
        return conversation;
    }

    private ChatConversation ensureAiConversation(String type) {
        ChatConversation exist = conversationMapper.selectOne(
                new LambdaQueryWrapper<ChatConversation>().eq(ChatConversation::getType, type).last("LIMIT 1"));
        if (exist != null) {
            return exist;
        }
        ChatConversation conversation = new ChatConversation();
        conversation.setType(type);
        conversation.setTitle("AI_INTERVIEW".equals(type) ? "AI 面试训练" : "政策问答");
        conversation.setAi(true);
        conversation.setLatestSeq(0L);
        conversationMapper.insert(conversation);
        return conversation;
    }

    private void requireMember(Long conversationId, Long userId) {
        if (conversationMapper.existsMember(conversationId, userId) == 0) {
            throw BizException.of(ResultCode.FORBIDDEN, "你不是该会话成员");
        }
    }

    private int clampSize(Integer size) {
        if (size == null || size <= 0) {
            return 30;
        }
        return Math.min(size, 100);
    }
}
