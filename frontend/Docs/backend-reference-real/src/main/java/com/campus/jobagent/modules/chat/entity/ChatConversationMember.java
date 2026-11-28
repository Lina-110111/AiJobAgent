package com.campus.jobagent.modules.chat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 会话成员。
 *
 * <p>读扩散模型下唯一按用户预写的数据：谁有资格读哪个会话。
 * 注意这里刻意不存 unread_count —— 未读数由 chat_read_receipt 位点推导，
 * 存计数器会导致多端在线时重复累加（同一条消息推给两端就 +2）。
 */
@Data
@TableName("chat_conversation_member")
public class ChatConversationMember {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long conversationId;

    private Long userId;

    private LocalDateTime createTime;
}
