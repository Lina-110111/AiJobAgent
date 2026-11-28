package com.campus.jobagent.modules.chat.dto;

import lombok.Data;

/**
 * 会话列表行（对应前端 ChatConversation）。
 * seq = 会话 latest_seq（多端同步游标）；unread 由位点推导，AI 会话恒 0。
 */
@Data
public class ChatConversationVO {

    private Long id;
    private String type;
    private String title;
    private Boolean ai;
    /** 会话最新 seq，前端存为 seqByConversation 游标 */
    private Long seq;

    /** DIRECT 会话的对方；AI 会话为 0 */
    private Long peerId;
    private String peerName;
    private String peerRole;
    /** 服务层填充：对方是否在线（查在线注册表） */
    private Boolean online;

    private Long unread;
    private String lastMessage;
    /** Jackson（time-zone=Asia/Shanghai）序列化为 ISO 串，前端 new Date() 可直接解析 */
    private java.time.LocalDateTime lastTime;
}
