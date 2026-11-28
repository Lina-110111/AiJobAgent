package com.campus.jobagent.config;

import com.campus.jobagent.modules.chat.ws.JwtHandshakeInterceptor;
import com.campus.jobagent.modules.chat.ws.StompAuthChannelInterceptor;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketTransportRegistration;

/**
 * WebSocket(STOMP) 配置。
 *
 * <p>端点 /ws（白名单已放行 /ws/**，握手鉴权在 JwtHandshakeInterceptor 里做，
 * 与前端 src/store/chat.ts 的 brokerURL 及 CONNECT 头 Authorization 对齐）。
 *
 * <p>/user/queue/chat    —— 消息体推送（保留兼容）
 * /user/queue/sync    —— 多端同步事件（跨设备已读/会话变更/群事件）
 * /user/queue/pong    —— 应用层心跳回执
 * /app/chat/**        —— 客户端发出的心跳等
 */
@Configuration
@EnableWebSocketMessageBroker
@RequiredArgsConstructor
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final JwtHandshakeInterceptor jwtHandshakeInterceptor;
    private final StompAuthChannelInterceptor stompAuthChannelInterceptor;

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // 原生 + SockJS 共存的标准写法就是同路径注册两次：
        // 不带 withSockJS 的那次提供原生 WebSocket（前端 stompjs 直连 ws://host/ws），
        // 带 withSockJS 的那次提供 /ws/** 的 SockJS 回退。
        // 只注册 withSockJS 版本会让原生升级请求返回 400 —— 前端用的正是原生直连，必须保留第一次注册。
        registry.addEndpoint("/ws")
                .setAllowedOriginPatterns("*")
                .addInterceptors(jwtHandshakeInterceptor)
                .setHandshakeHandler(new PrincipalHandshakeHandler());
        registry.addEndpoint("/ws")
                .setAllowedOriginPatterns("*")
                .addInterceptors(jwtHandshakeInterceptor)
                .setHandshakeHandler(new PrincipalHandshakeHandler())
                .withSockJS();
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        // 简单内存代理即可支撑用户级队列；跨实例扇出由 chat 模块的 Redis Pub/Sub 完成，
        // 不用 relay（RedisStompRelay 依赖外置 STOMP broker，课程环境不引入）
        registry.enableSimpleBroker("/queue", "/topic");
        registry.setApplicationDestinationPrefixes("/app");
        registry.setUserDestinationPrefix("/user");
    }

    @Override
    public void configureWebSocketTransport(WebSocketTransportRegistration registration) {
        registration.setMessageSizeLimit(64 * 1024)
                .setSendBufferSizeLimit(512 * 1024)
                .setSendTimeLimit(20 * 1000);
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        // CONNECT 帧鉴权必须挂在入站通道上：浏览器无法自定义 WS 握手头，token 在 CONNECT 帧里
        registration.interceptors(stompAuthChannelInterceptor);
        registration.taskExecutor().corePoolSize(4).maxPoolSize(8);
    }
}
