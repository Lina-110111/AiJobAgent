package com.campus.jobagent.modules.chat.dto;

import com.campus.jobagent.modules.chat.entity.ChatMessage;
import lombok.Data;

import java.util.List;

/**
 * 聊天模块的请求/响应体集中定义（与前端 src/types/api.ts 一一对应）。
 * 脚手架惯例：小对象集中一个文件，用嵌套静态类表达，避免文件碎片化。
 */
public final class ChatDtos {

    private ChatDtos() {
    }

    /** 会话内消息页：四种取法（默认最近一页 / beforeId / afterId / beforeSeq） */
    @Data
    public static class MessageQuery {
        private Long beforeId;
        private Long afterId;
        /** 会话内 seq 游标（新：多端同步推荐用这个翻页） */
        private Long beforeSeq;
        private Integer size;
    }

    @Data
    public static class SendReq {
        private String content;
        private String clientMsgId;
    }

    @Data
    public static class CreateConvReq {
        /** DIRECT / AI_INTERVIEW / POLICY_QA */
        private String type;
        private Long peerId;
    }

    @Data
    public static class ReadReq {
        /** 已读到的会话内 seq；缺省按会话最新 seq 处理（兼容旧前端） */
        private Long seq;
    }

    /** GET /chat/sync/delta 响应 */
    @Data
    public static class DeltaVO {
        /**
         * 下一次请求应带的游标：
         * 会话模式 = 会话内 seq；账号模式 = 消息全局 id（跨会话单调）。
         * 两种游标不互换，前端按调用模式分别保存。
         */
        private long cursor;
        private List<ChatMessage> messages;
        private List<ReadReceiptItem> readReceipts;
        /** true 表示增量过多被截断，客户端应整表刷新 */
        private boolean truncated;
    }

    @Data
    public static class ReadReceiptItem {
        private Long conversationId;
        private Long seq;
    }

    /** POST /chat/messages/batch：离线消息批量补发 */
    @Data
    public static class BatchReq {
        private List<BatchItem> messages;
    }

    @Data
    public static class BatchItem {
        private Long conversationId;
        private String content;
        /** 幂等键（uk_client_msg_id） */
        private String clientMsgId;
        /** 客户端时间，仅展示排序参考，服务端不信任 */
        private String clientTime;
    }

    @Data
    public static class BatchVO {
        private List<Accepted> accepted;
        private List<Failed> failed;
    }

    @Data
    public static class Accepted {
        private String clientMsgId;
        private Long id;
        private Long seq;
        private Long conversationId;
    }

    @Data
    public static class Failed {
        private String clientMsgId;
        private String reason;
        /** false=重试无意义（非成员/内容违规），客户端直接终态 */
        private boolean retryable;
    }

    /** GET /chat/contacts */
    @Data
    public static class ContactVO {
        private Long userId;
        private String name;
        private String role;
        private Boolean online;
    }

    /** GET /chat/stats */
    @Data
    public static class StatsVO {
        private long onlineCount;
        private long conversationCount;
        private long messageCount;
        private List<ContactVO> onlineUsers;
    }
}
