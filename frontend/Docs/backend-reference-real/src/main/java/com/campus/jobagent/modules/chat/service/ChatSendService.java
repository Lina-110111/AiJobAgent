package com.campus.jobagent.modules.chat.service;

import com.campus.jobagent.modules.chat.entity.ChatMessage;

/**
 * 消息写入服务（REST 发送入口）。
 *
 * <p>注意：前端 send() 拿到 200 只代表"已入队"（返回 status=QUEUED），
 * 真正的落库完成通过 WebSocket 回执确认（本工程为同步落库，回执即刻到达）。
 */
public interface ChatSendService {

    /**
     * 发送一条消息：成员校验 → 分配 seq → 幂等落库 → 推进会话游标 → 事件广播。
     *
     * @param deviceId 请求头 X-Device-Id，可空；用于事件回声过滤
     */
    ChatMessage send(Long userId, Long conversationId, String content, String clientMsgId, String deviceId);
}
