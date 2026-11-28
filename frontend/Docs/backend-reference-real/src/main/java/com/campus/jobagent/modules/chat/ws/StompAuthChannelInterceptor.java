package com.campus.jobagent.modules.chat.ws;

import com.campus.jobagent.common.constant.SecurityConstants;
import com.campus.jobagent.security.JwtTokenProvider;
import io.jsonwebtoken.Claims;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageBuilder;
import org.springframework.stereotype.Component;

/**
 * STOMP CONNECT 帧鉴权（真正的鉴权点）。
 *
 * <p>为什么不能只在 HTTP 握手验 token：浏览器原生 WebSocket 不允许自定义 HTTP 请求头，
 * 前端 chat.ts 的 connectHeaders.Authorization 只会出现在 STOMP CONNECT 帧里，晚于 HTTP 升级。
 * 握手期能拿到 token 的只有 Node 客户端与 ?token= 查询串，所以握手拦截器只做"有则验"的加速，
 * 这里才是强制关卡：CONNECT 不带有效令牌一律拒绝连接。
 *
 * <p>通过后把 Principal（name = userId 字符串）写进 CONNECT 帧头：
 * /user/queue/* 用户级路由、@MessageMapping 的 Principal 参数、
 * SimpUserRegistry 的按用户查询，全部依赖这个名字。
 */
@Component
@RequiredArgsConstructor
public class StompAuthChannelInterceptor implements ChannelInterceptor {

    private final JwtTokenProvider jwtTokenProvider;
    private final com.campus.jobagent.modules.chat.service.ChatOnlineRegistry onlineRegistry;

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = StompHeaderAccessor.wrap(message);
        if (StompCommand.CONNECT != accessor.getCommand()) {
            return message;
        }
        // ① 浏览器路径：CONNECT 帧头（stompjs connectHeaders）
        String header = accessor.getFirstNativeHeader(SecurityConstants.AUTH_HEADER);
        String token = header != null && header.startsWith(SecurityConstants.TOKEN_PREFIX)
                ? header.substring(SecurityConstants.TOKEN_PREFIX.length()).trim()
                : null;
        if (token != null && jwtTokenProvider.validate(token)) {
            Claims claims = jwtTokenProvider.parseClaims(token);
            Number userId = claims.get(SecurityConstants.CLAIM_USER_ID, Number.class);
            if (userId != null) {
                return withPrincipal(message, accessor, String.valueOf(userId.longValue()));
            }
        }
        // ② 握手期已验过令牌（HTTP 头 / ?token= 场景）：复用握手结果，不重复解析
        Object handshaked = accessor.getSessionAttributes() == null
                ? null
                : accessor.getSessionAttributes().get(JwtHandshakeInterceptor.ATTR_USER_ID);
        if (handshaked instanceof Long userId) {
            return withPrincipal(message, accessor, String.valueOf(userId));
        }
        throw new MessageDeliveryException("WebSocket 鉴权失败：缺少有效令牌");
    }

    private Message<?> withPrincipal(Message<?> message, StompHeaderAccessor accessor, String name) {
        accessor.setUser(() -> name);
        // 连接成功即登记在线：否则用户连上后到首个心跳（最长 20s）期间，
        // 广播目标过滤会把他当离线剔除，出现"已连接但收不到推送"的窗口。
        try {
            onlineRegistry.beat(Long.parseLong(name));
        } catch (NumberFormatException ignored) {
            // Principal 非数字（理论上不会发生，签发方保证）
        }
        return MessageBuilder.createMessage(message.getPayload(), accessor.getMessageHeaders());
    }
}
