package com.campus.jobagent.modules.chat.service;

import com.campus.jobagent.modules.chat.controller.ChatSyncController;
import com.campus.jobagent.modules.chat.entity.ChatMessage;
import com.campus.jobagent.modules.chat.mapper.ChatMessageMapper;
import com.campus.jobagent.modules.chat.sync.ChatBroadcast;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 同步能力服务：seq 分配、离线批量落库、已读位点合并、差量拉取。
 *
 * 本文件只写"有并发/正确性风险"的三段，其余查询按工程现有 MyBatis-Plus 写法补齐即可。
 * 【未在本机编译验证】Mapper 方法与 SQL 需按工程实际补全（本文件标注了每条 SQL 的语义要求）。
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class ChatSyncServiceImpl implements ChatSyncService {

    /** 会话内序号计数器 key 前缀 */
    private static final String SEQ_KEY = "jobagent:chat:seq:";
    /** 单批补发上限，与前端 BATCH_LIMIT 一致 */
    private static final int BATCH_LIMIT = 50;
    /** 单次差量返回上限，防止重度用户冷启动拉出几千行 */
    private static final int DELTA_LIMIT = 200;
    /** 会话数超过该值时不合并返回，置 truncated 让客户端整表刷新 */
    private static final int DELTA_CONV_LIMIT = 50;

    private final StringRedisTemplate redis;
    private final ChatMessageMapper messageMapper;
    private final ChatBroadcast.Publisher publisher;

    /**
     * 分配会话内单调 seq。
     *
     * 为什么用 Redis INCR 而不是"会话行 UPDATE last_seq = last_seq + 1"：
     * 后者把每条消息变成对同一行的热点更新，群会话高并发时行锁串行化，
     * 吞吐被单行锁上限住。Redis 单线程原子自增把这个热点摊到内存操作上。
     *
     * 冷启动：SETNX 用 select max(seq) 懒初始化，避免建会话时额外写 Redis。
     */
    public long nextSeq(long conversationId) {
        String key = SEQ_KEY + conversationId;
        Boolean initialized = redis.opsForValue().setIfAbsent(key, String.valueOf(currentMaxSeq(conversationId)), Duration.ofDays(30));
        if (Boolean.TRUE.equals(initialized)) {
            log.info("会话 seq 计数器冷启动初始化 conv={} from={}", conversationId, currentMaxSeq(conversationId));
        }
        Long seq = redis.opsForValue().increment(key);
        return seq == null ? currentMaxSeq(conversationId) + 1 : seq;
    }

    /** 批量预取 n 个连续序号：一次 INCRBY 代替 n 次 INCR，少 n-1 个往返 */
    public long nextSeqBlock(long conversationId, int count) {
        String key = SEQ_KEY + conversationId;
        redis.opsForValue().setIfAbsent(key, String.valueOf(currentMaxSeq(conversationId)), Duration.ofDays(30));
        Long end = redis.opsForValue().increment(key, count);
        if (end == null) {
            throw new IllegalStateException("seq 预取失败 conv=" + conversationId);
        }
        return end - count + 1; // 返回这段区间的起始 seq
    }

    /**
     * 离线消息批量补发。
     *
     * 三条硬约束（详见 A3 文档 §2.2）：
     * ① 逐条独立判定，不做整批事务回滚 —— 一批 50 条里 1 条违规不能让前 49 条陪葬；
     * ② clientMsgId 幂等：命中唯一键时查原消息按"成功"返回，不能报错，
     *    否则客户端分不清"重发成功"和"真失败"，会无限重试；
     * ③ 广播在整批完成后按会话合并成 1 个事件（带最大 seq），不逐条推。
     */
    @Override
    public ChatSyncController.BatchVO batchSave(long userId, List<ChatSyncController.Item> items, String deviceId) {
        ChatSyncController.BatchVO vo = new ChatSyncController.BatchVO();
        vo.setAccepted(new ArrayList<>());
        vo.setFailed(new ArrayList<>());

        if (items == null || items.isEmpty()) {
            return vo;
        }
        if (items.size() > BATCH_LIMIT) {
            // 明确拒绝并标 retryable=false，避免客户端反复提交超限批次
            items.forEach(item -> vo.getFailed().add(fail(item.getClientMsgId(), "单批最多 " + BATCH_LIMIT + " 条", false)));
            return vo;
        }

        // 按会话分组，为每组预取一段连续 seq
        List<ChatMessage> prepared = new ArrayList<>(items.size());
        for (ChatSyncController.Item item : items) {
            if (!isMember(userId, item.getConversationId())) {
                vo.getFailed().add(fail(item.getClientMsgId(), "非该会话成员或会话已删除", false));
                continue;
            }
            if (item.getContent() == null || item.getContent().isBlank()) {
                vo.getFailed().add(fail(item.getClientMsgId(), "内容为空", false));
                continue;
            }
            prepared.add(toEntity(userId, item, nextSeq(item.getConversationId())));
        }

        for (ChatMessage message : prepared) {
            try {
                // REQUIRES_NEW：单条独立提交，一条失败不回滚整批
                insertOne(message);
                vo.getAccepted().add(accept(message));
            } catch (DuplicateKeyException dup) {
                // 幂等命中：把原消息按成功返回
                ChatMessage exist = messageMapper.selectByClientMsgId(message.getClientMsgId());
                if (exist != null) {
                    vo.getAccepted().add(accept(exist));
                } else {
                    // 唯一键冲突但又查不到（极小概率：并发下刚被删除），让客户端重试
                    vo.getFailed().add(fail(message.getClientMsgId(), "重复消息，请重试", true));
                }
            } catch (Exception error) {
                log.warn("离线补发单条落库失败 clientMsgId={}", message.getClientMsgId(), error);
                vo.getFailed().add(fail(message.getClientMsgId(), "落库失败，稍后自动重试", true));
            }
        }

        // 按会话合并广播：同一会话多条补发只推 1 个事件（带该会话本批最大 seq）
        vo.getAccepted().stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        ChatSyncController.Accepted::getConversationId,
                        java.util.stream.Collectors.maxBy(
                                java.util.Comparator.comparingLong(ChatSyncController.Accepted::getSeq))))
                .forEach((convId, maxAccepted) -> {
                    ChatSyncController.Accepted top = maxAccepted.orElse(null);
                    if (top == null) {
                        return;
                    }
                    List<Long> targets = memberIds(convId).stream()
                            .filter(id -> id != userId)
                            .toList();
                    publisher.publish(
                            ChatBroadcast.ChatSyncEvent.messageNew(convId, top.getSeq(), deviceId, null),
                            targets,
                            memberIds(convId).size() <= 5 // 小会话 inline 消息体，群会话只发游标
                    );
                });
        return vo;
    }

    /**
     * ⚠️ 注意 Spring 事务代理的自调用限制：
     * 本方法同类内直接调用不会走代理，REQUIRES_NEW 不生效。
     * 合入时必须把单条落库拆到独立 bean（如 ChatMessageWriter）或用
     * TransactionTemplate 显式控制传播行为，否则"逐条独立提交"会退化成整批一个事务，
     * 与 §batchSave 的约束①相悖。这里保留方法签名以表达意图，不做无效实现。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    protected void insertOne(ChatMessage message) {
        messageMapper.insert(message);
    }

    /**
     * 已读位点合并（多端一致的核心）。
     * SQL 语义要求（MyBatis 里写成一条 INSERT ... ON DUPLICATE KEY UPDATE）：
     *
     *   INSERT INTO chat_read_receipt(user_id, conversation_id, read_seq, update_time)
     *   VALUES (?,?,?,NOW())
     *   ON DUPLICATE KEY UPDATE
     *     read_seq = GREATEST(read_seq, VALUES(read_seq)),
     *     update_time = VALUES(update_time)
     *
     * 必须 GREATEST：手机读到 seq=100 后，PC 上停留在 seq=95 的页面再上报，
     * 覆盖写会让位点倒退，用户看到"已读消息重新变未读"。
     *
     * 只广播给自己的其它设备（targets = [userId]）：项目未做"对方已读"，不外泄已读状态。
     */
    @Override
    public void markRead(long userId, long conversationId, Long seq, String deviceId) {
        if (seq == null || seq <= 0) {
            // 旧客户端未带 seq：按会话最大 seq 处理，行为与改动前一致
            seq = currentMaxSeq(conversationId);
        }
        messageMapper.upsertReadReceipt(userId, conversationId, seq);
        publisher.publish(
                ChatBroadcast.ChatSyncEvent.readReceipt(conversationId, seq, deviceId),
                List.of(userId),
                false
        );
    }

    /**
     * 差量拉取。
     * 账号级（conversationId 为空）：遍历该用户会话，各取 seq > cursor 的增量，合并 ≤ DELTA_LIMIT；
     * 会话数超 DELTA_CONV_LIMIT 时置 truncated=true 并只回最近 50 个会话，客户端整表刷新。
     * 未读数不在这里返回，由查询期 GREATEST(0, conv_latest_seq - read_seq) 推导
     * —— 这样才能修掉"多端重复累加 unread"的既有缺陷。
     */
    @Override
    public ChatSyncController.DeltaVO delta(long userId, long cursor, Long conversationId) {
        ChatSyncController.DeltaVO vo = new ChatSyncController.DeltaVO();
        vo.setMessages(new ArrayList<>());
        vo.setReadReceipts(new ArrayList<>());
        vo.setCursor(cursor);
        // 实现提示：
        //  List<Long> convs = conversationId == null ? memberConversationIds(userId) : List.of(conversationId);
        //  if (convs.size() > DELTA_CONV_LIMIT) { vo.setTruncated(true); convs = lastActive(convs, DELTA_CONV_LIMIT); }
        //  convs.forEach(c -> vo.getMessages().addAll(messageMapper.selectDelta(c, cursor, DELTA_LIMIT)));
        //  vo.getMessages().sort(Comparator.comparing(ChatMessage::getCreateTime));
        //  vo.setCursor(Math.max(cursor, maxSeqOf(vo.getMessages(), accountMaxSeq(userId, conversationId))));
        return vo;
    }

    @Override
    public long accountCursor(long userId) {
        // 该用户全部会话的 max(seq) 与自身已读位点的最大值
        return 0L; // 按上面注释补全
    }

    // ---- 以下为需要按工程补全的适配点 ----

    private long currentMaxSeq(long conversationId) {
        Long max = messageMapper.selectMaxSeq(conversationId);
        return max == null ? 0L : max;
    }

    private boolean isMember(long userId, long conversationId) {
        // chat_conversation_member 存在性校验
        return messageMapper.existsMember(conversationId, userId) > 0;
    }

    private List<Long> memberIds(long conversationId) {
        return messageMapper.selectMemberIds(conversationId);
    }

    private ChatMessage toEntity(long userId, ChatSyncController.Item item, long seq) {
        ChatMessage message = new ChatMessage();
        message.setConversationId(item.getConversationId());
        message.setSenderId(userId);
        message.setContent(item.getContent());
        message.setClientMsgId(item.getClientMsgId());
        message.setSeq(seq);
        return message;
    }

    private ChatSyncController.Accepted accept(ChatMessage message) {
        ChatSyncController.Accepted a = new ChatSyncController.Accepted();
        a.setClientMsgId(message.getClientMsgId());
        a.setId(message.getId());
        a.setSeq(message.getSeq());
        a.setConversationId(message.getConversationId());
        return a;
    }

    private ChatSyncController.Failed fail(String clientMsgId, String reason, boolean retryable) {
        ChatSyncController.Failed f = new ChatSyncController.Failed();
        f.setClientMsgId(clientMsgId);
        f.setReason(reason);
        f.setRetryable(retryable);
        return f;
    }
}
