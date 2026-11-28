package com.campus.jobagent.modules.chat.ws;

import com.campus.jobagent.common.constant.SecurityConstants;
import com.campus.jobagent.security.JwtTokenProvider;
import com.campus.jobagent.security.LoginUser;
import com.campus.jobagent.security.LoginUserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * STOMP 握手鉴权：从 CONNECT 帧的 Authorization 头解析 JWT，把 userId 作为 Principal。
 *
 * <p>WebSocket 握手本身已在 Security 白名单中放行（/ws/**），真正的身份校验放在这里，
 * 令牌非法时直接拒绝建立会话，避免匿名连接订阅别人的 /user/queue/chat。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StompAuthChannelInterceptor implements ChannelInterceptor {

    private final JwtTokenProvider jwtTokenProvider;
    private final LoginUserService loginUserService;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(message);
        if (!StompCommand.CONNECT.equals(accessor.getCommand())) {
            return message;
        }

        String token = resolveToken(accessor.getFirstNativeHeader(SecurityConstants.AUTH_HEADER));
        if (token == null || !jwtTokenProvider.validate(token)) {
            throw new MessageDeliveryException("WebSocket 连接鉴权失败：令牌缺失或已过期");
        }
        LoginUser loginUser = loginUserService.loadUserById(jwtTokenProvider.getUserId(token));
        if (!loginUser.isEnabled()) {
            throw new MessageDeliveryException("WebSocket 连接鉴权失败：账号已停用");
        }

        accessor.setUser(new StompPrincipal(String.valueOf(loginUser.getUserId())));
        Map<String, Object> attributes = accessor.getSessionAttributes();
        if (attributes != null) {
            attributes.put("userId", loginUser.getUserId());
            attributes.put("username", loginUser.getUsername());
            attributes.put("roleCode", loginUser.getRoleCode());
        }
        return message;
    }

    private String resolveToken(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        if (header.startsWith(SecurityConstants.TOKEN_PREFIX)) {
            return header.substring(SecurityConstants.TOKEN_PREFIX.length()).trim();
        }
        return header.trim();
    }
}
