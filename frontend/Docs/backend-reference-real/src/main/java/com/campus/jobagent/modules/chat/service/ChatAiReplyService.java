package com.campus.jobagent.modules.chat.service;

import com.campus.jobagent.agent.AgentOrchestrator;
import com.campus.jobagent.agent.AgentScene;
import com.campus.jobagent.modules.chat.entity.ChatConversation;
import com.campus.jobagent.modules.chat.entity.ChatMessage;
import com.campus.jobagent.modules.chat.mapper.ChatConversationMapper;
import com.campus.jobagent.modules.chat.mapper.ChatMessageMapper;
import com.campus.jobagent.modules.chat.sync.ChatBroadcast;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * AI 会话自动回复（AI 面试训练 / 政策问答）。
 *
 * <p>复用工程既有 Agent 栈：AgentOrchestrator 内部自动处理
 * "LLM 可用走大模型、不可用降级本地规则引擎"（AI_ENABLED=false 时纯本地，课程演示零依赖）。
 *
 * <p>AI 会话只有用户一个成员，为什么还要广播？——多端同步：
 * 学生在 PC 上和 AI 面试，回复也要出现在他手机的同一个会话里。
 * 广播目标就是该用户的其它设备（排除发起端由前端 deviceId 回声过滤完成）。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ChatAiReplyService {

    private static final int MAX_REPLY_LENGTH = 4000;

    private final AgentOrchestrator agentOrchestrator;
    private final ChatMessageMapper messageMapper;
    private final ChatConversationMapper conversationMapper;
    private final ChatSeqAllocator seqAllocator;
    private final ChatBroadcast.Publisher publisher;

    /** 工程 @EnableAsync 已在启动类开启；AI 调用失败只记日志，绝不让用户侧报错 */
    @Async
    public void replyAsync(ChatConversation conversation, ChatMessage question) {
        try {
            AgentScene scene = switch (conversation.getType()) {
                case "AI_INTERVIEW" -> AgentScene.INTERVIEW_EVALUATION;
                default -> AgentScene.POLICY_QA;
            };
            AgentOrchestrator.AgentResult result = agentOrchestrator.run(scene, question.getContent());
            String reply = render(result.data());

            ChatMessage answer = new ChatMessage();
            answer.setConversationId(conversation.getId());
            answer.setSenderId(0L);
            answer.setSenderName(conversation.getTitle());
            answer.setReceiverId(question.getSenderId());
            answer.setContent(reply);
            answer.setMsgType("TEXT");
            answer.setAi(true);
            answer.setSeq(seqAllocator.next(conversation.getId()));
            messageMapper.insert(answer);
            conversationMapper.advanceLatestSeq(conversation.getId(), answer.getSeq());

            publisher.publish(
                    ChatBroadcast.ChatSyncEvent.messageNew(conversation.getId(), answer.getSeq(), null, answer),
                    List.of(question.getSenderId()),
                    true);
        } catch (Exception error) {
            log.warn("AI 会话自动回复失败 conversationId={}", conversation.getId(), error);
        }
    }

    /** AgentResult.data 结构随场景不同：优先取 answer/content/summary 等常见键，取不到就整体转文本 */
    private String render(Map<String, Object> data) {
        if (data == null || data.isEmpty()) {
            return "（智能体暂无返回，请换个问法试试）";
        }
        for (String key : List.of("answer", "content", "summary", "explanation", "comment")) {
            Object value = data.get(key);
            if (value instanceof String text && !text.isBlank()) {
                return truncate(text);
            }
        }
        StringBuilder builder = new StringBuilder();
        data.forEach((key, value) -> {
            if (value instanceof String text && !text.isBlank()) {
                builder.append(text).append('\n');
            }
        });
        return truncate(builder.isEmpty() ? String.valueOf(data) : builder.toString().trim());
    }

    private String truncate(String text) {
        return text.length() <= MAX_REPLY_LENGTH ? text : text.substring(0, MAX_REPLY_LENGTH) + "…";
    }
}
