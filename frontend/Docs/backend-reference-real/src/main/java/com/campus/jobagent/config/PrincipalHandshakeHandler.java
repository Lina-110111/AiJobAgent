package com.campus.jobagent.config;

import com.campus.jobagent.modules.chat.ws.JwtHandshakeInterceptor;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.support.DefaultHandshakeHandler;

import java.security.Principal;
import java.util.Map;

/**
 * 用握手期解析出的 userId 作为 Principal.name。
 *
 * <p>convertAndSendToUser("12", "/queue/chat", ...) 的用户级路由就是拿这个名字匹配，
 * 因此全后端约定：用户级队列的用户名一律是 userId 的字符串形式。
 */
public class PrincipalHandshakeHandler extends DefaultHandshakeHandler {

    @Override
    protected Principal determineUser(ServerHttpRequest request, WebSocketHandler wsHandler,
                                      Map<String, Object> attributes) {
        Object userId = attributes.get(JwtHandshakeInterceptor.ATTR_USER_ID);
        if (userId == null) {
            return null;
        }
        String name = String.valueOf(userId);
        return () -> name;
    }
}
