package com.campus.jobagent.modules.chat.ws;

import com.campus.jobagent.modules.chat.service.ChatPresenceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.SimpMessageHeaderAccessor;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.messaging.SessionConnectedEvent;
import org.springframework.web.socket.messaging.SessionDisconnectEvent;

import java.security.Principal;

/**
 * WebSocket 连接事件监听：连接建立 / 断开时维护 Redis 在线状态。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ChatPresenceListener {

    private final ChatPresenceService presenceService;

    /** CONNECT 成功：写入在线状态。 */
    @EventListener
    public void onConnected(SessionConnectedEvent event) {
        Principal user = event.getUser();
        if (user == null) {
            return;
        }
        String sessionId = SimpMessageHeaderAccessor.getSessionId(event.getMessage().getHeaders());
        Long userId = parseUserId(user);
        if (userId != null) {
            presenceService.online(userId, sessionId);
            log.debug("WebSocket 上线：userId={}, sessionId={}", userId, sessionId);
        }
    }

    /** 连接断开（关页面、网络中断等）：移除在线状态。 */
    @EventListener
    public void onDisconnected(SessionDisconnectEvent event) {
        Principal user = event.getUser();
        if (user == null) {
            return;
        }
        Long userId = parseUserId(user);
        if (userId != null) {
            presenceService.offline(userId, event.getSessionId());
            log.debug("WebSocket 下线：userId={}, sessionId={}", userId, event.getSessionId());
        }
    }

    private Long parseUserId(Principal user) {
        try {
            return Long.valueOf(user.getName());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
