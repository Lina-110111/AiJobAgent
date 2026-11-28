package com.campus.jobagent.modules.chat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableLogic;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 聊天会话。
 *
 * <p>latestSeq 是会话内最新 seq 的冗余列：列表页算未读数（latest_seq - read_seq）
 * 时不必对消息表做 MAX 聚合。它只在插入新消息时取 max 更新，不是并发正确性的依据
 * （seq 正确性由 Redis INCR + uk_conv_seq 保证）。
 */
@Data
@TableName("chat_conversation")
public class ChatConversation {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** DIRECT / AI_INTERVIEW / POLICY_QA / GROUP */
    private String type;

    private String title;

    /** 是否 AI 会话：AI 回复不计入未读 */
    private Boolean ai;

    @TableField("latest_seq")
    private Long latestSeq;

    private LocalDateTime createTime;

    private LocalDateTime updateTime;

    @TableLogic
    private Integer deleted;
}
