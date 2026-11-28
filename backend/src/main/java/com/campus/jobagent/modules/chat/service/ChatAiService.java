package com.campus.jobagent.modules.chat.service;

import com.campus.jobagent.agent.AgentOrchestrator;
import com.campus.jobagent.agent.AgentScene;
import com.campus.jobagent.modules.chat.entity.ChatConversation;
import com.campus.jobagent.modules.policy.entity.PolicyItem;
import com.campus.jobagent.modules.policy.service.PolicyItemService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * AI 会话回复：复用项目已有的智能体调度器。
 *
 * <p>政策问答 → {@link AgentScene#POLICY_QA}（带政策库上下文，输出 answer + citations）；
 * AI 面试 → {@link AgentScene#INTERVIEW_EVALUATION}（对学生的回答做点评）。
 * 大模型不可用时 AgentOrchestrator 会自动降级到本地规则引擎，保证聊天始终有回复。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChatAiService {

    private static final int POLICY_LIMIT = 5;

    private static final int CONTENT_LIMIT = 300;

    private final AgentOrchestrator agentOrchestrator;
    private final PolicyItemService policyItemService;

    /** 根据会话类型生成回复文本。 */
    public String reply(String conversationType, String question) {
        try {
            if (ChatConversation.TYPE_POLICY_QA.equals(conversationType)) {
                return policyReply(question);
            }
            return interviewReply(question);
        } catch (Exception e) {
            log.warn("AI 回复生成失败：{}", e.getMessage());
            return "AI 助手暂时有点忙，请稍后再试。你的问题我已经收到：" + question;
        }
    }

    private String policyReply(String question) {
        StringBuilder payload = new StringBuilder("【政策资料】\n");
        List<PolicyItem> policies = policyItemService.pageItems(1, POLICY_LIMIT, null, null, null).getRecords();
        if (policies.isEmpty()) {
            payload.append("（政策库暂无数据）\n");
        }
        int index = 1;
        for (PolicyItem item : policies) {
            payload.append('[').append(index++).append("] ")
                    .append(item.getTitle())
                    .append(" | ").append(item.getPublishOrg() == null ? "未知发布单位" : item.getPublishOrg())
                    .append('\n')
                    .append(abbreviate(item.getContent(), CONTENT_LIMIT))
                    .append('\n');
        }
        payload.append("【学生提问】\n").append(question);

        AgentOrchestrator.AgentResult result = agentOrchestrator.run(AgentScene.POLICY_QA, payload.toString());
        Object answer = result.data().get("answer");
        return answer == null || String.valueOf(answer).isBlank()
                ? "现有政策库中未收录该内容，建议咨询学校就业指导中心。"
                : String.valueOf(answer);
    }

    private String interviewReply(String answerText) {
        AgentOrchestrator.AgentResult result = agentOrchestrator.run(
                AgentScene.INTERVIEW_EVALUATION,
                "【模拟面试】请以面试官视角点评下面这段学生回答：\n" + answerText);
        Map<String, Object> data = result.data();

        StringBuilder reply = new StringBuilder();
        Object comment = data.get("comment");
        reply.append("【面试官点评】").append(comment == null ? "回答已收到。" : comment).append('\n');
        Object improvements = data.get("improvements");
        if (improvements instanceof List<?> list && !list.isEmpty()) {
            reply.append("【改进建议】\n");
            int index = 1;
            for (Object item : list) {
                if (item instanceof Map<?, ?> map) {
                    reply.append(index++).append(". ")
                            .append(map.get("problem") == null ? "" : map.get("problem"));
                    Object better = map.get("betterAnswer");
                    if (better != null) {
                        reply.append(" → 参考回答：").append(better);
                    }
                    reply.append('\n');
                }
            }
        }
        Object highlights = data.get("highlights");
        if (highlights instanceof List<?> list && !list.isEmpty()) {
            reply.append("【亮点】").append(String.join("；", list.stream().map(String::valueOf).toList()));
        }
        return reply.toString().trim();
    }

    private String abbreviate(String text, int limit) {
        if (text == null) {
            return "";
        }
        String plain = text.replaceAll("\\s+", " ").trim();
        return plain.length() <= limit ? plain : plain.substring(0, limit) + "...";
    }
}
