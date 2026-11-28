package com.campus.jobagent.modules.chat.service;

import com.campus.jobagent.modules.chat.entity.ChatMessage;
import com.campus.jobagent.modules.chat.mapper.ChatConversationMapper;
import com.campus.jobagent.modules.chat.mapper.ChatMessageMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 单条消息落库（独立 bean 存在的原因：事务传播）。
 *
 * <p>批量补发要求"逐条独立提交"——一批 50 条里 1 条失败不能让前 49 条陪葬。
 * REQUIRES_NEW 必须经由 Spring 代理调用才生效，若写成 ChatService 的私有方法
 * 同类自调用，代理会被绕过、传播行为静默失效，整批退化成一个大事务。
 * 所以单独成 bean，由 ChatService 注入调用。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ChatMessageWriter {

    private final ChatMessageMapper messageMapper;
    private final ChatConversationMapper conversationMapper;
    private final ChatSeqAllocator seqAllocator;

    /**
     * 幂等插入一条消息并推进会话游标。
     *
     * @return 已存在的同 clientMsgId 消息（幂等命中）或新插入的消息
     * @throws DuplicateKeyException seq 重号且无法用幂等解释时抛出，由调用方决定重试
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public ChatMessage insertIdempotent(ChatMessage message) {
        if (message.getClientMsgId() != null) {
            ChatMessage exist = messageMapper.selectByClientMsgId(message.getClientMsgId());
            if (exist != null) {
                return exist;
            }
        }
        try {
            messageMapper.insert(message);
        } catch (DuplicateKeyException dup) {
            if (message.getClientMsgId() != null) {
                ChatMessage exist = messageMapper.selectByClientMsgId(message.getClientMsgId());
                if (exist != null) {
                    return exist;
                }
            }
            // seq 重号（Redis 丢数据后重发号）：对账重取一次，仍失败则向上抛
            message.setSeq(seqAllocator.realign(message.getConversationId()));
            messageMapper.insert(message);
        }
        conversationMapper.advanceLatestSeq(message.getConversationId(), message.getSeq());
        return message;
    }
}
