package com.campus.jobagent.modules.chat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 群聊成员。
 */
@Data
@TableName("chat_conversation_member")
public class ChatConversationMember implements Serializable {

    public static final String ROLE_OWNER = "OWNER";
    public static final String ROLE_MEMBER = "MEMBER";

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long conversationId;

    private Long userId;

    /** OWNER 群主 / MEMBER 普通成员 */
    private String memberRole;

    private LocalDateTime joinedAt;

    /** 1 有效 / 0 已移除 */
    private Integer status;

    public boolean isOwner() {
        return ROLE_OWNER.equals(memberRole);
    }
}
