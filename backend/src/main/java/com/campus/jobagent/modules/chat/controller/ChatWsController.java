package com.campus.jobagent.modules.chat.controller;

import com.campus.jobagent.modules.chat.service.ChatPresenceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Controller;

import java.security.Principal;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * WebSocket 业务入口：应用层心跳。
 *
 * <p>STOMP 协议心跳只保证连接不断，不会刷新 Redis 在线状态；
 * 前端每 20 秒向 {@code /app/chat/heartbeat} 发一次应用层心跳，
 * 服务端刷新 Redis 中的 session 时间戳，并回一条 {@code /user/queue/pong} 让前端感知服务端存活。
 */
@Slf4j
@Controller
@RequiredArgsConstructor
public class ChatWsController {

    private final ChatPresenceService presenceService;
    private final SimpMessagingTemplate messagingTemplate;

    @MessageMapping("/chat/heartbeat")
    public void heartbeat(Principal principal, SimpMessageHeaderAccessor accessor) {
        if (principal == null) {
            return;
        }
        try {
            Long userId = Long.valueOf(principal.getName());
            presenceService.heartbeat(userId, accessor.getSessionId());
            Map<String, Object> pong = new LinkedHashMap<>();
            pong.put("type", "PONG");
            pong.put("userId", userId);
            pong.put("onlineCount", presenceService.onlineCount());
            pong.put("timestamp", System.currentTimeMillis());
            messagingTemplate.convertAndSendToUser(principal.getName(), "/queue/pong", pong);
        } catch (NumberFormatException e) {
            log.debug("心跳忽略：非法用户主体 {}", principal.getName());
        }
    }
}
