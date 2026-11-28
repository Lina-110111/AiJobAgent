package com.campus.jobagent.modules.chat.service;

import com.campus.jobagent.modules.chat.dto.ChatDtos;
import com.campus.jobagent.modules.chat.entity.ChatConversation;
import com.campus.jobagent.modules.chat.entity.ChatMessage;
import com.campus.jobagent.modules.chat.mapper.ChatConversationMapper;
import com.campus.jobagent.modules.chat.sync.ChatBroadcast;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 离线消息批量补发（作业待研究问题「离线消息批量写入」的服务端）。
 *
 * <p>三条硬约束（方案 A3 §2.2）：
 * ① 逐条独立提交 —— 单条落库走 ChatMessageWriter 的 REQUIRES_NEW（独立 bean，
 *    规避同类自调用导致代理失效、传播行为静默退化成整批一个事务）；
 * ② clientMsgId 幂等 —— 重复提交命中唯一键时按"成功"返回原消息，
 *    绝不返回错误，否则客户端无法区分重发成功与真失败，会无限重试；
 * ③ 广播合并 —— 整批完成后按会话聚合为 1 个事件（带该会话本批最大 seq），
 *    50 条消息不推 50 次。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ChatBatchService {

    private static final int BATCH_LIMIT = 50;
    private static final int MAX_CONTENT_LENGTH = 2000;

    private final ChatConversationMapper conversationMapper;
    private final ChatSeqAllocator seqAllocator;
    private final ChatMessageWriter messageWriter;
    private final ChatBroadcast.Publisher publisher;

    public ChatDtos.BatchVO batchSave(Long userId, List<ChatDtos.BatchItem> items, String deviceId) {
        ChatDtos.BatchVO vo = new ChatDtos.BatchVO();
        vo.setAccepted(new ArrayList<>());
        vo.setFailed(new ArrayList<>());
        if (items == null || items.isEmpty()) {
            return vo;
        }
        if (items.size() > BATCH_LIMIT) {
            // 明确拒绝且 retryable=false：防止客户端反复提交超限批次刷接口
            items.forEach(item -> vo.getFailed().add(
                    fail(item.getClientMsgId(), "单批最多 " + BATCH_LIMIT + " 条", false)));
            return vo;
        }

        String senderName = com.campus.jobagent.common.util.SecurityUtils.getLoginUser().getRealName();
        Map<Long, ChatConversation> convCache = new HashMap<>();
        // 按会话分组预取 seq：同会话多条只走一次 Redis（nextBlock），少 n-1 次往返
        Map<Long, List<ChatDtos.BatchItem>> byConversation = new HashMap<>();

        for (ChatDtos.BatchItem item : items) {
            if (item.getConversationId() == null || item.getClientMsgId() == null
                    || item.getClientMsgId().isBlank()) {
                vo.getFailed().add(fail(item.getClientMsgId(), "缺少 clientMsgId 或会话 id", false));
                continue;
            }
            String text = item.getContent() == null ? "" : item.getContent().trim();
            if (text.isEmpty() || text.length() > MAX_CONTENT_LENGTH) {
                vo.getFailed().add(fail(item.getClientMsgId(), "内容为空或超长", false));
                continue;
            }
            ChatConversation conversation = convCache.computeIfAbsent(
                    item.getConversationId(), id -> conversationMapper.selectById(id));
            if (conversation == null
                    || conversationMapper.existsMember(item.getConversationId(), userId) == 0) {
                vo.getFailed().add(fail(item.getClientMsgId(), "非该会话成员或会话已删除", false));
                continue;
            }
            byConversation.computeIfAbsent(item.getConversationId(), k -> new ArrayList<>()).add(item);
        }

        for (Map.Entry<Long, List<ChatDtos.BatchItem>> entry : byConversation.entrySet()) {
            Long conversationId = entry.getKey();
            List<ChatDtos.BatchItem> group = entry.getValue();
            long seq = seqAllocator.nextBlock(conversationId, group.size());
            for (ChatDtos.BatchItem item : group) {
                ChatMessage message = buildMessage(conversationId, userId, senderName, item, seq++);
                try {
                    ChatMessage saved = messageWriter.insertIdempotent(message);
                    ChatDtos.Accepted accepted = new ChatDtos.Accepted();
                    accepted.setClientMsgId(item.getClientMsgId());
                    accepted.setId(saved.getId());
                    accepted.setSeq(saved.getSeq());
                    accepted.setConversationId(conversationId);
                    vo.getAccepted().add(accepted);
                } catch (Exception error) {
                    log.warn("批量补发单条落库失败 clientMsgId={}", item.getClientMsgId(), error);
                    vo.getFailed().add(fail(item.getClientMsgId(), "落库失败，稍后自动重试", true));
                }
            }
        }

        // 按会话合并广播：每会话 1 个事件，seq 取该会话本批最大值
        Map<Long, Long> maxSeqByConversation = new HashMap<>();
        vo.getAccepted().forEach(accepted -> maxSeqByConversation.merge(
                accepted.getConversationId(), accepted.getSeq(), Math::max));
        maxSeqByConversation.forEach((conversationId, maxSeq) -> {
            ChatConversation conversation = convCache.get(conversationId);
            if (conversation == null || Boolean.TRUE.equals(conversation.getAi())) {
                return;
            }
            List<Long> members = conversationMapper.selectMemberIds(conversationId);
            List<Long> targets = members.stream().filter(id -> !id.equals(userId)).toList();
            boolean inline = members.size() <= ChatBroadcast.INLINE_MEMBER_THRESHOLD;
            publisher.publish(
                    ChatBroadcast.ChatSyncEvent.messageNew(conversationId, maxSeq, deviceId, null),
                    targets, inline);
        });
        // 提交排序稳定性：accepted 按入参顺序回，方便前端对位（幂等命中会保持原样）
        vo.getAccepted().sort(Comparator.comparing(ChatDtos.Accepted::getId));
        return vo;
    }

    private ChatMessage buildMessage(Long conversationId, Long userId, String senderName,
                                     ChatDtos.BatchItem item, long seq) {
        ChatMessage message = new ChatMessage();
        message.setConversationId(conversationId);
        message.setSeq(seq);
        message.setSenderId(userId);
        message.setSenderName(senderName);
        message.setReceiverId(0L);
        message.setContent(item.getContent().trim());
        message.setMsgType("TEXT");
        message.setClientMsgId(item.getClientMsgId());
        message.setAi(false);
        return message;
    }

    private ChatDtos.Failed fail(String clientMsgId, String reason, boolean retryable) {
        ChatDtos.Failed failed = new ChatDtos.Failed();
        failed.setClientMsgId(clientMsgId);
        failed.setReason(reason);
        failed.setRetryable(retryable);
        return failed;
    }
}
