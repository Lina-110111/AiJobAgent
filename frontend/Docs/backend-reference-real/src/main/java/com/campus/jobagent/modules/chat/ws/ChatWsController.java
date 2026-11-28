package com.campus.jobagent.modules.chat.ws;

import com.campus.jobagent.modules.chat.service.ChatOnlineRegistry;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.annotation.SendToUser;
import org.springframework.stereotype.Controller;

import java.security.Principal;

/**
 * STOMP 应用层入口：心跳。
 *
 * <p>前端 chat.ts 每 20s 发 /app/chat/heartbeat，服务端续在线 TTL 并回 /user/queue/pong
 * （前端据此刷新"心跳 x 秒前"）。
 *
 * <p>在线登记策略：以"带 Principal 的入站帧"为准（本心跳 + 发送消息链路），
 * 不在 SessionConnectedEvent/SessionDisconnectEvent 里增删 —— 这两个事件要么拿不到
 * Principal、要么断开时无法确定用户，误摘除会影响同账号其它设备的在线态。
 * 连接异常消失交给 Redis TTL（60s）自然过期。
 */
@Controller
@RequiredArgsConstructor
public class ChatWsController {

    private final ChatOnlineRegistry onlineRegistry;

    @MessageMapping("/chat/heartbeat")
    @SendToUser("/queue/pong")
    public String heartbeat(Principal principal) {
        if (principal != null) {
            onlineRegistry.beat(Long.parseLong(principal.getName()));
        }
        return "{}";
    }
}
