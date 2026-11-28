package com.campus.jobagent.modules.chat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 聊天消息：senderId = 0 表示 AI 助手。
 */
@Data
@TableName("chat_message")
public class ChatMessage implements Serializable {

    /** AI 助手固定用户 ID */
    public static final long AI_USER_ID = 0L;

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long conversationId;

    private Long senderId;

    private Long receiverId;

    private String content;

    /** TEXT / AI */
    private String msgType;

    /** 客户端消息 ID，用于幂等去重 */
    private String clientMsgId;

    /** 0 未读 / 1 已读 */
    private Integer readFlag;

    private LocalDateTime createTime;

    @TableLogic
    private Integer deleted;
}
