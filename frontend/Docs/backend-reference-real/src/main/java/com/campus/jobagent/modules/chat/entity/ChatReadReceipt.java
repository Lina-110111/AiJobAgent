package com.campus.jobagent.modules.chat.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 已读位点：按「用户 × 会话」唯一存一份，更新用 GREATEST 取 max。
 *
 * <p>必须取 max 而不是覆盖：手机读到 seq=100 后，PC 上停留在 seq=95 的页面
 * 再上报，覆盖写会让位点倒退，用户看到"已读消息重新变未读"。
 */
@Data
@TableName("chat_read_receipt")
public class ChatReadReceipt {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private Long conversationId;

    private Long readSeq;

    private LocalDateTime updateTime;
}
