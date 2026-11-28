package com.campus.jobagent.modules.chat.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;

import java.io.Serializable;
import java.util.List;
import java.util.Set;

/**
 * 跨实例同步事件广播（发布端 + 订阅端）。
 *
 * 选型依据见 Docs/A2-群发与多端同步选型方案.md §三：
 * 选 Redis Pub/Sub 而不是 MQ fanout，是因为这里广播的是「可丢失的通知」而不是数据本身，
 * 事件丢了由客户端 seq 游标补拉兜底；Redis 已在栈内，零新增运维。
 *
 * 换 MQ 时只需要替换本类的 publish() 和 onMessage()，
 * ChatSyncEvent 模型、seq 游标、前端代码全部不用动。
 *
 * 【未在本机编译验证】本机无后端源码与 Maven 仓库，本文件为可直接粘贴的参考实现；
 * 类路径按现有工程包结构（com.campus.jobagent.modules.chat）假设，合入时按实际包名调整。
 */
public final class ChatBroadcast {

    /** 广播频道名。多环境共用一个 Redis 时请把环境标识拼进频道名。 */
    public static final String CHANNEL = "jobagent:chat:broadcast";

    private ChatBroadcast() {
    }

    /**
     * 同步事件。必须保持字段极小（不带消息体是默认策略）：
     * 群会话事件量 = 在线命中端数 × 包体，包体放大直接影响 Redis 出口。
     */
    @Data
    public static class ChatSyncEvent implements Serializable {
        /** MESSAGE_NEW / READ_RECEIPT / CONV_CHANGED */
        private String type;
        private Long conversationId;
        /** 会话内序号，客户端与本地游标比较即可判断是否落后 */
        private Long seq;
        /** 发起设备标识，消费端做回声过滤（自己推给自己时丢弃） */
        private String deviceId;
        /** 可选：小会话（成员数少）时 inline 消息体，省一次 HTTP */
        private Object message;
        /** 目标用户；仅在发布端使用，投递给本机 Session 后不透传给前端 */
        private transient List<Long> targetUserIds;

        public static ChatSyncEvent messageNew(Long conversationId, Long seq, String deviceId, Object message) {
            ChatSyncEvent event = new ChatSyncEvent();
            event.type = "MESSAGE_NEW";
            event.conversationId = conversationId;
            event.seq = seq;
            event.deviceId = deviceId;
            event.message = message;
            return event;
        }

        public static ChatSyncEvent readReceipt(Long conversationId, Long seq, String deviceId) {
            ChatSyncEvent event = new ChatSyncEvent();
            event.type = "READ_RECEIPT";
            event.conversationId = conversationId;
            event.seq = seq;
            event.deviceId = deviceId;
            return event;
        }
    }

    /** 一次广播的信封：事件 + 该事件要送达哪些用户 */
    @Data
    public static class BroadcastEnvelope implements Serializable {
        private ChatSyncEvent event;
        private List<Long> targetUserIds;
        /** 广播序号，便于日志里串起一次群发的扩散过程 */
        private String traceId;
    }

    @Component
    @RequiredArgsConstructor
    @Slf4j
    public static class Publisher {

        private final StringRedisTemplate redis;
        private final SimpMessagingTemplate messaging;
        private final ObjectMapper objectMapper;
        /**
         * 在线态判定。适配点：请替换为工程现有的在线态组件
         * （现有实现已在 Redis 维护在线集合，聊天 stats 接口即用它统计在线人数）。
         */
        private final ChatOnlineRegistry onlineRegistry;

        /**
         * 发送链路末尾调用。
         *
         * 关键顺序：先本地直投，再 Redis 广播。
         * 本地直投让本实例的用户少绕一次 Redis（省 1 个 RTT），
         * 订阅端再收到同一事件时，靠 deviceId 回声过滤 + 前端 clientMsgId 去重保证不重复渲染。
         *
         * @param inlineMessage 成员数少的会话把消息体带上，省客户端一次 delta 请求；群会话传 false
         */
        public void publish(ChatSyncEvent event, List<Long> targetUserIds, boolean inlineMessage) {
            if (targetUserIds == null || targetUserIds.isEmpty()) {
                return;
            }
            // ① 离线用户直接从目标里剔除：他们的增量靠上线后 /sync/delta 批量补拉，不占广播量
            List<Long> online = targetUserIds.stream()
                    .filter(onlineRegistry::isOnline)
                    .toList();
            if (online.isEmpty()) {
                log.debug("目标全部离线，跳过广播 conversationId={} size={}", event.getConversationId(), targetUserIds.size());
                return;
            }

            // ② 本实例直投：Spring 的用户级队列只会命中注册在本 JVM 的 Session，安全
            ChatSyncEvent localEvent = inlineMessage ? event : stripMessage(event);
            online.forEach(userId -> messaging.convertAndSendToUser(String.valueOf(userId), "/queue/sync", localEvent));

            // ③ 跨实例广播：包体极小，不带消息体（除非 inline）
            try {
                BroadcastEnvelope envelope = new BroadcastEnvelope();
                envelope.setEvent(inlineMessage ? event : stripMessage(event));
                envelope.setTargetUserIds(online);
                redis.convertAndSend(CHANNEL, objectMapper.writeValueAsString(envelope));
            } catch (Exception error) {
                // 广播失败绝不影响消息落库与主流程：客户端有游标补拉，退化为"晚一点看到"
                log.warn("跨实例广播失败，已退化为客户端游标补拉 conversationId={}",
                        event.getConversationId(), error);
            }
        }

        private ChatSyncEvent stripMessage(ChatSyncEvent event) {
            ChatSyncEvent copy = new ChatSyncEvent();
            copy.setType(event.getType());
            copy.setConversationId(event.getConversationId());
            copy.setSeq(event.getSeq());
            copy.setDeviceId(event.getDeviceId());
            copy.setMessage(null);
            return copy;
        }
    }

    @Component
    @RequiredArgsConstructor
    @Slf4j
    public static class Subscriber implements MessageListener {

        private final SimpMessagingTemplate messaging;
        private final ObjectMapper objectMapper;
        /** 本机连接注册表（Spring 自动装配 DefaultSimpUserRegistry） */
        private final org.springframework.messaging.simp.user.SimpUserRegistry userRegistry;

        /** 订阅注册由 ChatSyncRedisConfig 完成（此处不持有容器，避免 bean 循环依赖） */

        @Override
        public void onMessage(Message message, byte[] pattern) {
            BroadcastEnvelope envelope;
            try {
                envelope = objectMapper.readValue(message.getBody(), BroadcastEnvelope.class);
            } catch (Exception error) {
                log.warn("广播信封解析失败，已丢弃", error);
                return;
            }
            if (envelope == null || envelope.getEvent() == null || envelope.getTargetUserIds() == null) {
                return;
            }
            Set<Long> localUsers = envelope.getTargetUserIds().stream()
                    // 本实例没有该用户的连接 → 直接丢弃，不做重投、不进内存队列。
                    // 这是刻意的：事件可丢，客户端有 seq 游标；实例内维护重投队列要处理内存上限与
                    // 实例重启丢队列，收益远小于成本（见 A2 文档 §四 关键取舍）。
                    .filter(this::hasLocalSession)
                    .collect(java.util.stream.Collectors.toSet());
            localUsers.forEach(userId -> messaging.convertAndSendToUser(
                    String.valueOf(userId), "/queue/sync", envelope.getEvent()));
        }

        /**
         * 只查本机 JVM 内的连接注册表：SimpUserRegistry 只登记本实例的会话，
         * 因此它天然就是"这个用户是否连在我这个实例上"的判定依据。
         */
        private boolean hasLocalSession(Long userId) {
            try {
                return userRegistry.getUsers().stream()
                        .anyMatch(user -> user.getName().equals(String.valueOf(userId)));
            } catch (Exception error) {
                // 判断不了就按"可能在线"处理：多一次无效投递，代价小于漏投递
                log.debug("本机会话查询异常，按可能在线处理 userId={}", userId, error);
                return true;
            }
        }
    }
}
