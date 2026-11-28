package com.campus.jobagent.modules.chat.sync;

import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.stereotype.Component;

import java.io.Serializable;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 跨实例同步事件广播（发布端 + 订阅端）。
 *
 * <p>选型：Redis Pub/Sub（理由与升级触发线见前端工程 Docs/A2 文档 §三）。
 * 核心前提——广播的是"可丢失的通知"而不是数据：事件只带 {type, conversationId, seq, deviceId}，
 * 数据本体在 MySQL，事件丢失由客户端按游标调 /chat/sync/delta 补回。
 * 可靠性不由通道保证，所以不为其付持久化的成本。
 *
 * <p>换 MQ fanout 时只替换 publish()/onMessage() 的实现，
 * ChatSyncEvent 模型、seq 游标、前端代码全部不动。
 */
public final class ChatBroadcast {

    /** 广播频道名。多环境共用一个 Redis 时把环境标识拼进频道名。 */
    public static final String CHANNEL = "jobagent:chat:broadcast";

    /** 小会话阈值：成员数不超过它才在事件里 inline 消息体，省客户端一次 HTTP */
    public static final int INLINE_MEMBER_THRESHOLD = 5;

    private ChatBroadcast() {
    }

    /** 同步事件（前端 ChatSyncEvent 对齐）。保持字段极小：广播量 = 命中端数 × 包体。 */
    @Data
    public static class ChatSyncEvent implements Serializable {
        /** MESSAGE_NEW / READ_RECEIPT / CONV_CHANGED */
        private String type;
        private Long conversationId;
        /** 会话内序号；客户端与本地游标比较即可判断是否落后 */
        private Long seq;
        /** 发起设备标识（X-Device-Id）：消费端与自己的 deviceId 比对做回声过滤 */
        private String deviceId;
        /** 可选：小会话 inline 消息体 */
        private Object message;

        public static ChatSyncEvent messageNew(long conversationId, long seq, String deviceId, Object message) {
            ChatSyncEvent event = new ChatSyncEvent();
            event.type = "MESSAGE_NEW";
            event.conversationId = conversationId;
            event.seq = seq;
            event.deviceId = deviceId;
            event.message = message;
            return event;
        }

        public static ChatSyncEvent readReceipt(long conversationId, long seq, String deviceId) {
            ChatSyncEvent event = new ChatSyncEvent();
            event.type = "READ_RECEIPT";
            event.conversationId = conversationId;
            event.seq = seq;
            event.deviceId = deviceId;
            return event;
        }

        public static ChatSyncEvent convChanged(long conversationId) {
            ChatSyncEvent event = new ChatSyncEvent();
            event.type = "CONV_CHANGED";
            event.conversationId = conversationId;
            return event;
        }
    }

    /** 一次广播的信封：事件 + 要送达哪些用户 */
    @Data
    public static class BroadcastEnvelope implements Serializable {
        private ChatSyncEvent event;
        private List<Long> targetUserIds;
    }

    @Component
    @RequiredArgsConstructor
    @Slf4j
    public static class Publisher {

        private final StringRedisTemplate redis;
        private final SimpMessagingTemplate messaging;
        private final ObjectMapper objectMapper;
        private final com.campus.jobagent.modules.chat.service.ChatOnlineRegistry onlineRegistry;

        /**
         * 发送/已读链路末尾调用。顺序：先本地直投，再 Redis 广播——
         * 本地直投让本实例用户少绕一次 Redis；跨实例部分经订阅端落到持有连接的实例。
         *
         * @param inlineMessage true=事件带消息体（小会话），false=只带游标（群会话）
         */
        public void publish(ChatSyncEvent event, List<Long> targetUserIds, boolean inlineMessage) {
            if (targetUserIds == null || targetUserIds.isEmpty()) {
                return;
            }
            // 离线目标直接剔除：他们的增量靠上线后 /sync/delta 批量补拉，不占广播量
            List<Long> online = onlineRegistry.filterOnline(targetUserIds);
            if (online.isEmpty()) {
                return;
            }
            ChatSyncEvent payload = inlineMessage ? event : stripMessage(event);

            // ① 本实例直投：Spring 用户级队列只会命中注册在本 JVM 的 Session，安全
            online.forEach(userId -> {
                messaging.convertAndSendToUser(String.valueOf(userId), "/queue/sync", payload);
                // 兼容通道：带消息体时同步推一份到 /queue/chat（前端旧订阅路径），
                // 前端按 clientMsgId 去重，双通道重复推送无副作用
                if (payload.getMessage() != null) {
                    messaging.convertAndSendToUser(String.valueOf(userId), "/queue/chat", payload.getMessage());
                }
            });

            // ② 跨实例广播（本实例收到的重复事件由前端 clientMsgId 去重 + deviceId 回声过滤兜住）
            try {
                BroadcastEnvelope envelope = new BroadcastEnvelope();
                envelope.setEvent(payload);
                envelope.setTargetUserIds(online);
                redis.convertAndSend(CHANNEL, objectMapper.writeValueAsString(envelope));
            } catch (Exception error) {
                // 广播失败绝不影响消息落库：退化为"晚一点看到"，数据零丢失
                log.warn("跨实例广播失败，退化为客户端游标补拉 conversationId={}",
                        event.getConversationId(), error);
            }
        }

        private ChatSyncEvent stripMessage(ChatSyncEvent event) {
            return switch (event.getType()) {
                case "MESSAGE_NEW" -> ChatSyncEvent.messageNew(
                        event.getConversationId(), event.getSeq(), event.getDeviceId(), null);
                case "READ_RECEIPT" -> ChatSyncEvent.readReceipt(
                        event.getConversationId(), event.getSeq(), event.getDeviceId());
                default -> ChatSyncEvent.convChanged(event.getConversationId());
            };
        }
    }

    @Component
    @RequiredArgsConstructor
    @Slf4j
    public static class Subscriber implements MessageListener {

        private final SimpMessagingTemplate messaging;
        private final ObjectMapper objectMapper;
        /** 只登记本实例连接的注册表：天然就是"该用户是否连在我这个实例"的判定 */
        private final SimpUserRegistry userRegistry;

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
            Set<String> localNames = userRegistry.getUsers()
                    .stream()
                    .map(user -> user.getName())
                    .collect(Collectors.toSet());
            // 只投给连在本实例的用户；未命中的直接丢弃——刻意不做实例内重投队列：
            // 事件可丢（客户端有游标），而重投队列要处理内存上限与实例重启丢失，收益远小于成本。
            envelope.getTargetUserIds().stream()
                    .map(String::valueOf)
                    .filter(localNames::contains)
                    .forEach(name -> {
                        messaging.convertAndSendToUser(name, "/queue/sync", envelope.getEvent());
                        // 与本地直投保持一致：带消息体时补推兼容通道，前端按 clientMsgId 去重
                        if (envelope.getEvent().getMessage() != null) {
                            messaging.convertAndSendToUser(name, "/queue/chat", envelope.getEvent().getMessage());
                        }
                    });
        }

        /** Set<Long> 版本留作测试断言辅助 */
        static Set<Long> localUserIds(SimpUserRegistry registry) {
            return registry.getUsers().stream().map(u -> Long.valueOf(u.getName())).collect(Collectors.toSet());
        }
    }
}
