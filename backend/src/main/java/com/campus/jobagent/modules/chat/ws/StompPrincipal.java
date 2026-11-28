package com.campus.jobagent.modules.chat.ws;

import java.security.Principal;

/**
 * STOMP 连接主体：name 固定为 userId 字符串。
 *
 * <p>Spring 的 {@code convertAndSendToUser(userId, ...)} 依赖 Principal.getName() 做用户目的地匹配，
 * 所以这里不复用登录用户名，直接用用户 ID。
 */
public record StompPrincipal(String name) implements Principal {

    @Override
    public String getName() {
        return name;
    }
}
