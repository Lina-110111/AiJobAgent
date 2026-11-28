package com.campus.jobagent.modules.chat.controller;

import com.campus.jobagent.common.api.Result;
import com.campus.jobagent.common.util.SecurityUtils;
import com.campus.jobagent.modules.chat.dto.ChatDtos.AddMembersRequest;
import com.campus.jobagent.modules.chat.dto.ChatDtos.ChatStatsVO;
import com.campus.jobagent.modules.chat.dto.ChatDtos.ContactVO;
import com.campus.jobagent.modules.chat.dto.ChatDtos.ConversationVO;
import com.campus.jobagent.modules.chat.dto.ChatDtos.CreateConversationRequest;
import com.campus.jobagent.modules.chat.dto.ChatDtos.GroupMemberVO;
import com.campus.jobagent.modules.chat.dto.ChatDtos.MessageVO;
import com.campus.jobagent.modules.chat.dto.ChatDtos.SendMessageRequest;
import com.campus.jobagent.modules.chat.service.ChatPresenceService;
import com.campus.jobagent.modules.chat.service.ChatService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 实时聊天 REST 接口：会话、历史消息、发送（入队）、已读、在线状态、统计。
 *
 * <p>消息推送走 WebSocket：连接 {@code /ws}，订阅 {@code /user/queue/chat}。
 */
@Tag(name = "实时聊天", description = "WebSocket(STOMP) 一对一聊天 / AI 面试 / 政策问答 / 在线状态")
@RestController
@RequestMapping("/api/chat")
@RequiredArgsConstructor
public class ChatController {

    private final ChatService chatService;
    private final ChatPresenceService presenceService;

    @Operation(summary = "我的会话列表")
    @GetMapping("/conversations")
    public Result<List<ConversationVO>> conversations() {
        return Result.ok(chatService.list(SecurityUtils.getUserId()));
    }

    @Operation(summary = "新建或复用会话：type=DIRECT|GROUP|AI_INTERVIEW|POLICY_QA")
    @PostMapping("/conversations")
    public Result<ConversationVO> create(@RequestBody CreateConversationRequest request) {
        return Result.ok(chatService.create(SecurityUtils.getUserId(), request));
    }

    @Operation(summary = "群成员列表")
    @GetMapping("/conversations/{id}/members")
    public Result<List<GroupMemberVO>> members(@PathVariable Long id) {
        return Result.ok(chatService.members(SecurityUtils.getUserId(), id));
    }

    @Operation(summary = "群主添加成员")
    @PostMapping("/conversations/{id}/members")
    public Result<List<GroupMemberVO>> addMembers(@PathVariable Long id,
                                                  @RequestBody AddMembersRequest request) {
        return Result.ok("成员已添加",
                chatService.addMembers(SecurityUtils.getUserId(), id, request));
    }

    @Operation(summary = "群主移除成员")
    @DeleteMapping("/conversations/{id}/members/{userId}")
    public Result<Void> removeMember(@PathVariable Long id, @PathVariable Long userId) {
        chatService.removeMember(SecurityUtils.getUserId(), id, userId);
        return Result.ok("成员已移除", null);
    }

    @Operation(summary = "历史消息：不传游标取最近一页；beforeId 上滑翻页；afterId 断线重连补拉")
    @GetMapping("/conversations/{id}/messages")
    public Result<List<MessageVO>> messages(@PathVariable Long id,
                                            @RequestParam(required = false) Long beforeId,
                                            @RequestParam(required = false) Long afterId,
                                            @RequestParam(defaultValue = "30") int size) {
        return Result.ok(chatService.messages(SecurityUtils.getUserId(), id, beforeId, afterId, size));
    }

    @Operation(summary = "发送消息（入队后立即返回，落库与推送由消费者完成）")
    @PostMapping("/conversations/{id}/messages")
    public Result<Map<String, Object>> send(@PathVariable Long id,
                                            @RequestBody SendMessageRequest request) {
        return Result.ok(chatService.send(SecurityUtils.getUserId(), id, request));
    }

    @Operation(summary = "标记会话已读")
    @PostMapping("/conversations/{id}/read")
    public Result<Void> read(@PathVariable Long id) {
        chatService.markRead(SecurityUtils.getUserId(), id);
        return Result.ok();
    }

    @Operation(summary = "可发起聊天的辅导员列表")
    @GetMapping("/contacts")
    public Result<List<ContactVO>> contacts() {
        return Result.ok(chatService.contacts(SecurityUtils.getUserId()));
    }

    @Operation(summary = "某个用户是否在线")
    @GetMapping("/online/{userId}")
    public Result<Boolean> online(@PathVariable Long userId) {
        return Result.ok(presenceService.isOnline(userId));
    }

    @Operation(summary = "实时通讯统计（在线人数 / 会话数 / 消息数），可复用到数据看板")
    @GetMapping("/stats")
    public Result<ChatStatsVO> stats() {
        return Result.ok(chatService.stats());
    }
}
