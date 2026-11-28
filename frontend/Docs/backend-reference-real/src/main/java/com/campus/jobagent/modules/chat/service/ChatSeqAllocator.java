package com.campus.jobagent.modules.chat.service;

import com.campus.jobagent.modules.chat.mapper.ChatMessageMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 会话内 seq 分配器。
 *
 * <p>为什么 Redis INCR 而不是"会话行 UPDATE latest_seq = latest_seq + 1"：
 * 后者把每条消息变成同一行的热点更新，群会话高并发下行锁串行化，
 * 吞吐被一行锁上限住。Redis 单线程原子自增把热点摊到内存操作上。
 *
 * <p>正确性双保险：
 * ① INCR 原子性保证并发拿号不重叠；
 * ② uk_conv_seq 唯一索引兜底 —— Redis 丢数据（重启未持久化/主从切换）导致
 *    重号时，插入直接失败而非写脏数据，调用方捕获 DuplicateKeyException 重新拿号。
 *
 * <p>冷启动：SETNX 以 select max(seq) 懒初始化，避免建会话时多写一次 Redis。
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ChatSeqAllocator {

    private static final String SEQ_KEY = "jobagent:chat:seq:";

    private final StringRedisTemplate redis;
    private final ChatMessageMapper messageMapper;

    /** 取一个会话内新 seq */
    public long next(long conversationId) {
        ensureInitialized(conversationId);
        Long seq = redis.opsForValue().increment(SEQ_KEY + conversationId);
        return seq == null ? fallbackNext(conversationId) : seq;
    }

    /**
     * 批量预取 count 个连续 seq，返回区间起始值 [start, start+count-1]。
     * 一次 INCRBY 代替 count 次 INCR，离线批量补发 50 条时少 49 次往返。
     */
    public long nextBlock(long conversationId, int count) {
        ensureInitialized(conversationId);
        Long end = redis.opsForValue().increment(SEQ_KEY + conversationId, count);
        if (end == null) {
            throw new IllegalStateException("seq 预取失败 conversationId=" + conversationId);
        }
        return end - count + 1;
    }

    /** 唯一键冲突后的恢复：把 Redis 校正到 DB 真实最大值再重新拿号（调用方只重试一次） */
    public long realign(long conversationId) {
        long maxSeq = currentMaxSeq(conversationId);
        redis.opsForValue().set(SEQ_KEY + conversationId, String.valueOf(maxSeq));
        log.warn("seq 计数器与 DB 对账：conversationId={} 校正为 {}", conversationId, maxSeq);
        return next(conversationId);
    }

    public long currentMaxSeq(long conversationId) {
        return messageMapper.selectMaxSeq(conversationId);
    }

    private void ensureInitialized(long conversationId) {
        Boolean initialized = redis.opsForValue().setIfAbsent(
                SEQ_KEY + conversationId,
                String.valueOf(messageMapper.selectMaxSeq(conversationId)),
                Duration.ofDays(30));
        if (Boolean.TRUE.equals(initialized)) {
            log.debug("seq 计数器冷启动初始化 conversationId={}", conversationId);
        }
    }

    private long fallbackNext(long conversationId) {
        // Redis 不可用时的降级：直接按 DB max+1（无并发保护，靠唯一索引拒重，
        // 调用方对 DuplicateKeyException 有重试；仅保证可用性，吞吐会下降）
        return messageMapper.selectMaxSeq(conversationId) + 1;
    }
}
