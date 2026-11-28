package com.campus.jobagent.modules.chat.dto;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 聊天模块的请求/响应对象。
 */
public final class ChatDtos {

    private ChatDtos() {
    }

    /** 新建会话请求：DIRECT 使用 peerId；GROUP 使用 title 和 memberIds。 */
    public record CreateConversationRequest(String type, Long peerId,
                                            String title, List<Long> memberIds) {
    }

    /** 发送消息请求。clientMsgId 由前端生成，用于断线重发时幂等去重。 */
    public record SendMessageRequest(String content, String clientMsgId) {
    }

    /** 会话列表项。 */
    public record ConversationVO(Long id,
                                 String type,
                                 String title,
                                 Long peerId,
                                 String peerName,
                                 String peerRole,
                                 boolean online,
                                 boolean ai,
                                 String lastMessage,
                                 LocalDateTime lastTime,
                                 long unread,
                                 long memberCount) {
    }

    /** 消息项。 */
    public record MessageVO(Long id,
                            Long conversationId,
                            Long senderId,
                            String senderName,
                            Long receiverId,
                            String content,
                            String msgType,
                            String clientMsgId,
                            LocalDateTime createTime,
                            boolean ai) {
    }

    /** 联系人（可发起一对一聊天的辅导员）。 */
    public record ContactVO(Long userId, String name, String role, boolean online) {
    }

    /** 群成员。 */
    public record GroupMemberVO(Long userId,
                                String username,
                                String realName,
                                String roleCode,
                                String memberRole) {
    }

    /** 添加群成员请求。 */
    public record AddMembersRequest(List<Long> userIds) {
    }

    /** 多端已读同步事件。 */
    public record ChatReadEventVO(String eventType,
                                  Long conversationId,
                                  Long userId,
                                  Long lastReadMessageId,
                                  LocalDateTime updateTime) {
    }

    /** 看板/页面顶部的实时通讯统计。 */
    public record ChatStatsVO(long onlineCount,
                             long conversationCount,
                             long messageCount,
                             List<Map<String, Object>> onlineUsers) {
    }
}
