package com.campus.jobagent.modules.chat.controller;

import com.campus.jobagent.common.api.Result;
import com.campus.jobagent.modules.chat.entity.ChatMessage;
import com.campus.jobagent.modules.chat.service.ChatSyncService;
import com.campus.jobagent.modules.chat.sync.ChatBroadcast;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 多端同步接口（差量拉取 + 已读位点）与离线批量补发接口。
 * 契约与前端 src/api/index.ts 的 chatApi.syncDelta / syncCursor / sendBatch / markRead 一一对应。
 * 方案设计见 Docs/A3-离线消息批量写入与多端实时同步方案.md。
 *
 * 【未在本机编译验证】本机无后端源码与依赖，本文件为参考实现：
 * Result / 权限注解 / 当前用户解析方式需按工程现有 common/api 与 security 包适配。
 */
@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatSyncController {

    private final ChatSyncService syncService;

    /** 冷启动对齐账号级游标：避免把历史消息当成新消息重复提示 */
    @GetMapping("/sync/cursor")
    public Result<CursorVO> cursor() {
        return Result.success(syncService.accountCursor(currentUser()));
    }

    /**
     * 按游标差量拉取。
     * conversationId 为空 → 账号级（该用户全部会话的增量合并，上限 200 条）；
     * 传 conversationId → 单会话增量（上限 200 条）。
     * 游标落后过多导致差量被清理时返回 truncated=true，客户端改为整表刷新。
     */
    @GetMapping("/sync/delta")
    public Result<DeltaVO> delta(@RequestParam long cursor,
                                 @RequestParam(required = false) Long conversationId) {
        return Result.success(syncService.delta(currentUser(), cursor, conversationId));
    }

    /**
     * 已读上报（带 seq）。幂等：服务端用 GREATEST 合并，多端乱序上报不会让位点倒退。
     * 上报后向该用户其它设备广播 READ_RECEIPT，实现多端红点一致。
     */
    @PostMapping("/conversations/{id}/read")
    public Result<Void> read(@org.springframework.web.bind.annotation.PathVariable long id,
                             @RequestBody(required = false) ReadReq req,
                             @RequestHeader(value = "X-Device-Id", required = false) String deviceId) {
        syncService.markRead(currentUser(), id, req == null ? null : req.getSeq(), deviceId);
        return Result.success(null);
    }

    /**
     * 离线消息批量补发：单批上限 50，逐条独立判定 + clientMsgId 幂等。
     * 返回逐条回执，客户端据此把本地占位消息替换为真实 id/seq，或按 retryable 决定重试。
     */
    @PostMapping("/messages/batch")
    public Result<BatchVO> batch(@RequestBody BatchReq req,
                                 @RequestHeader(value = "X-Device-Id", required = false) String deviceId) {
        return Result.success(syncService.batchSave(currentUser(), req.getMessages(), deviceId));
    }

    // ---- 请求/响应体（与前端 types/api.ts 对齐） ----

    @Data
    public static class CursorVO {
        private long cursor;
    }

    @Data
    public static class DeltaVO {
        private long cursor;
        private List<ChatMessage> messages;
        private List<ReadReceiptVO> readReceipts;
        /** true 表示游标过旧、增量已清理，客户端应整表刷新 */
        private boolean truncated;
    }

    @Data
    public static class ReadReceiptVO {
        private long conversationId;
        private long seq;
    }

    @Data
    public static class ReadReq {
        private Long seq;
    }

    @Data
    public static class BatchReq {
        private List<Item> messages;
    }

    @Data
    public static class BatchVO {
        private List<Accepted> accepted;
        private List<Failed> failed;
    }

    @Data
    public static class Item {
        private long conversationId;
        private String content;
        /** 幂等键，唯一索引 uk_client_msg_id */
        private String clientMsgId;
        /** 客户端时间，仅用于展示排序 */
        private String clientTime;
    }

    @Data
    public static class Accepted {
        private String clientMsgId;
        private long id;
        private Long seq;
        private long conversationId;
    }

    @Data
    public static class Failed {
        private String clientMsgId;
        private String reason;
        /** false 表示重试无意义（会话不存在、内容违规），客户端直接终态 */
        private boolean retryable;
    }

    /** 与工程现有当前用户解析方式适配（现有 controller 里的写法），此处不重复实现 */
    private long currentUser() {
        throw new UnsupportedOperationException("替换为工程现有的当前登录用户解析");
    }
}
