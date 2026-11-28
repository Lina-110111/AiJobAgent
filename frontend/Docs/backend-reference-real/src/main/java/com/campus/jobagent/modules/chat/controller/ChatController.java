package com.campus.jobagent.modules.chat.controller;

import com.campus.jobagent.common.api.Result;
import com.campus.jobagent.common.util.SecurityUtils;
import com.campus.jobagent.modules.chat.dto.ChatConversationVO;
import com.campus.jobagent.modules.chat.dto.ChatDtos;
import com.campus.jobagent.modules.chat.entity.ChatConversation;
import com.campus.jobagent.modules.chat.entity.ChatMessage;
import com.campus.jobagent.modules.chat.mapper.ChatConversationMapper;
import com.campus.jobagent.modules.chat.service.ChatBatchService;
import com.campus.jobagent.modules.chat.service.ChatQueryService;
import com.campus.jobagent.modules.chat.service.ChatSendService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 聊天 REST 接口（契约 = 前端 src/api/index.ts 的 chatApi，方案见前端工程 Docs/A2、A3）。
 *
 * <p>用户级前缀说明：工程 SecurityConfig 对 /api/** 统一鉴权，
 * 当前用户由 JWT 过滤器注入，这里全部走 SecurityUtils，不接受任何"传 userId"的参数。
 */
@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatController {

    private final ChatQueryService queryService;
    private final ChatSendService sendService;
    private final ChatBatchService batchService;
    private final ChatConversationMapper conversationMapper;

    /** 会话列表（unread 位点推导 + seq 游标 + 在线态） */
    @GetMapping("/conversations")
    public Result<List<ChatConversationVO>> conversations() {
        return Result.ok(queryService.listConversations(SecurityUtils.getUserId()));
    }

    /** 新建/复用会话 */
    @PostMapping("/conversations")
    public Result<ChatConversationVO> createConversation(@RequestBody ChatDtos.CreateConvReq req) {
        return Result.ok(queryService.createOrReuse(
                SecurityUtils.getUserId(), req.getType(), req.getPeerId()));
    }

    /** 移除会话（仅把自己移出成员列表，不删会话本体——读扩散下消息归会话） */
    @DeleteMapping("/conversations/{id}")
    public Result<Void> removeConversation(@PathVariable Long id) {
        conversationMapper.deleteMember(id, SecurityUtils.getUserId());
        return Result.ok();
    }

    /** 会话内消息分页：beforeId / afterId / beforeSeq / 默认最近一页 */
    @GetMapping("/conversations/{id}/messages")
    public Result<List<ChatMessage>> messages(@PathVariable Long id,
                                              @RequestParam(required = false) Long beforeId,
                                              @RequestParam(required = false) Long afterId,
                                              @RequestParam(required = false) Long beforeSeq,
                                              @RequestParam(required = false, defaultValue = "30") Integer size) {
        ChatDtos.MessageQuery query = new ChatDtos.MessageQuery();
        query.setBeforeId(beforeId);
        query.setAfterId(afterId);
        query.setBeforeSeq(beforeSeq);
        query.setSize(size);
        return Result.ok(queryService.pageMessages(SecurityUtils.getUserId(), id, query));
    }

    /**
     * 发送消息（异步入队语义：200 仅代表已受理）。
     * 本工程同步落库 + WebSocket 回执，前端以回执为准（见 chat.ts mergeMessage）。
     */
    @PostMapping("/conversations/{id}/messages")
    public Result<Map<String, String>> send(@PathVariable Long id,
                                            @RequestBody ChatDtos.SendReq req,
                                            @RequestHeader(value = "X-Device-Id", required = false) String deviceId) {
        ChatMessage saved = sendService.send(
                SecurityUtils.getUserId(), id, req.getContent(), req.getClientMsgId(), deviceId);
        return Result.ok(Map.of(
                "clientMsgId", saved.getClientMsgId() == null ? "" : saved.getClientMsgId(),
                "status", "QUEUED"));
    }

    /** 离线消息批量补发：≤50 条/批，逐条幂等，逐条回执 */
    @PostMapping("/messages/batch")
    public Result<ChatDtos.BatchVO> batch(@RequestBody ChatDtos.BatchReq req,
                                          @RequestHeader(value = "X-Device-Id", required = false) String deviceId) {
        return Result.ok(batchService.batchSave(SecurityUtils.getUserId(), req.getMessages(), deviceId));
    }

    /** 已读上报：GREATEST 合并 + 广播给自己的其它设备 */
    @PostMapping("/conversations/{id}/read")
    public Result<Void> markRead(@PathVariable Long id,
                                 @RequestBody(required = false) ChatDtos.ReadReq req,
                                 @RequestHeader(value = "X-Device-Id", required = false) String deviceId) {
        queryService.markRead(SecurityUtils.getUserId(), id,
                req == null ? null : req.getSeq(), deviceId);
        return Result.ok();
    }

    /** 冷启动游标对齐（账号模式：全局消息 id 最大值） */
    @GetMapping("/sync/cursor")
    public Result<Map<String, Long>> syncCursor() {
        return Result.ok(Map.of("cursor", queryService.accountCursor()));
    }

    /** 差量同步：传 conversationId 走会话 seq 游标，不传走账号全局 id 游标 */
    @GetMapping("/sync/delta")
    public Result<ChatDtos.DeltaVO> syncDelta(@RequestParam long cursor,
                                              @RequestParam(required = false) Long conversationId) {
        return Result.ok(queryService.delta(SecurityUtils.getUserId(), cursor, conversationId));
    }

    @GetMapping("/contacts")
    public Result<List<ChatDtos.ContactVO>> contacts() {
        return Result.ok(queryService.contacts(SecurityUtils.getUserId()));
    }

    @GetMapping("/online/{userId}")
    public Result<Boolean> online(@PathVariable Long userId) {
        return Result.ok(queryService.isOnline(userId));
    }

    @GetMapping("/stats")
    public Result<ChatDtos.StatsVO> stats() {
        return Result.ok(queryService.stats());
    }
}
