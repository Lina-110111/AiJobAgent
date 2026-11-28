package com.campus.jobagent.modules.chat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 聊天会话：一对一（学生-辅导员）或 AI 会话（AI 面试 / 政策问答）。
 */
@Data
@TableName("chat_conversation")
public class ChatConversation implements Serializable {

    public static final String TYPE_DIRECT = "DIRECT";
    public static final String TYPE_GROUP = "GROUP";
    public static final String TYPE_AI_INTERVIEW = "AI_INTERVIEW";
    public static final String TYPE_POLICY_QA = "POLICY_QA";

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 会话唯一键：DIRECT:小id:大id / AI_INTERVIEW:userId / POLICY_QA:userId */
    private String conversationKey;

    /** DIRECT / GROUP / AI_INTERVIEW / POLICY_QA */
    private String type;

    private Long participantAId;

    private Long participantBId;

    private String title;

    private String lastMessage;

    private LocalDateTime lastTime;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;

    /** 是否是 AI 会话（参与者 B 固定为 0）。 */
    public boolean isAi() {
        return TYPE_AI_INTERVIEW.equals(type) || TYPE_POLICY_QA.equals(type);
    }

    /** 是否是群聊。 */
    public boolean isGroup() {
        return TYPE_GROUP.equals(type);
    }
}
