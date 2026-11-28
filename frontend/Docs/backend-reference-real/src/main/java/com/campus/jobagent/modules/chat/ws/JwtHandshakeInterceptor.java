package com.campus.jobagent.modules.chat.ws;

import com.campus.jobagent.common.constant.SecurityConstants;
import com.campus.jobagent.security.JwtTokenProvider;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.http.server.ServletServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;

import java.util.Map;

/**
 * STOMP 握手鉴权：CONNECT 帧头 / Sec-WebSocket-Protocol / 查询串里取 JWT，
 * 验签失败直接拒绝握手（前端 chat.ts 把 token 放在 connectHeaders.Authorization）。
 *
 * <p>把 userId 写进会话属性，PrincipalHandshakeHandler 据此建 Principal，
 * /user/queue/xxx 的用户级路由按 Principal.name == userId 字符串匹配。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class JwtHandshakeInterceptor implements HandshakeInterceptor {

    public static final String ATTR_USER_ID = "WS_USER_ID";

    private final JwtTokenProvider jwtTokenProvider;

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        String token = resolveToken(request);
        // 握手期"有则验"：浏览器原生 WebSocket 无法自定义 HTTP 头，
        // 前端 token 在稍后的 STOMP CONNECT 帧里（由 StompAuthChannelInterceptor 强制校验）。
        // 此处若因缺 token 就拒绝握手，前端将永远连不上；但带了非法 token 可以立刻拒绝。
        if (token == null) {
            return true;
        }
        if (!jwtTokenProvider.validate(token)) {
            log.debug("WebSocket 握手被拒：token 非法 uri={}", request.getURI().getPath());
            return false;
        }
        try {
            Claims claims = jwtTokenProvider.parseClaims(token);
            Long userId = claims.get(SecurityConstants.CLAIM_USER_ID, Long.class);
            if (userId == null) {
                return false;
            }
            attributes.put(ATTR_USER_ID, userId);
            return true;
        } catch (Exception error) {
            log.debug("WebSocket 握手解析 token 失败", error);
            return false;
        }
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
        // 无需处理
    }

    private String resolveToken(ServerHttpRequest request) {
        String auth = request.getHeaders().getFirst(SecurityConstants.AUTH_HEADER);
        if (auth != null && auth.startsWith(SecurityConstants.TOKEN_PREFIX)) {
            return auth.substring(SecurityConstants.TOKEN_PREFIX.length());
        }
        // 浏览器原生 WebSocket 不能自定义请求头时的兜底：Sec-WebSocket-Protocol 携带
        String protocol = request.getHeaders().getFirst("Sec-WebSocket-Protocol");
        if (protocol != null && protocol.contains(SecurityConstants.TOKEN_PREFIX.trim())) {
            for (String item : protocol.split(",")) {
                if (!item.trim().equals("bearer") && !item.trim().isEmpty()) {
                    return item.trim();
                }
            }
        }
        if (request instanceof ServletServerHttpRequest servletRequest) {
            String param = servletRequest.getServletRequest().getParameter("token");
            if (param != null && !param.isBlank()) {
                return param;
            }
        }
        return null;
    }
}
