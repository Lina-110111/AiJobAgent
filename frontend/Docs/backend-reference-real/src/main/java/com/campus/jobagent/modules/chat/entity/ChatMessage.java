package com.campus.jobagent.modules.chat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 聊天消息（读扩散：一条消息只有 1 行，不按成员复制）。
 *
 * <p>seq 为会话内单调递增序号，是多端同步的游标：
 * 客户端带 cursor=seq 问"比它新的"，索引 uk_conv_seq 直接命中。
 * 不用全局自增 id 当游标的原因见方案文档 A3 §3.1。
 */
@Data
@TableName("chat_message")
public class ChatMessage {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long conversationId;

    /** 会话内单调递增序号（Redis INCR 分配，uk_conv_seq 唯一索引兜底） */
    private Long seq;

    private Long senderId;

    /** 冗余发送人名，列表渲染不再回查 sys_user */
    private String senderName;

    /** DIRECT 为对方用户；群 / AI 会话固定 0 */
    private Long receiverId;

    private String content;

    private String msgType;

    /** 客户端幂等键：离线批量补发靠它去重（uk_client_msg_id） */
    private String clientMsgId;

    private Boolean ai;

    private LocalDateTime createTime;
}
