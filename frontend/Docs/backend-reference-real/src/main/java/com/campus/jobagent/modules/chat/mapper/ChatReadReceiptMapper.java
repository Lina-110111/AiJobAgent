package com.campus.jobagent.modules.chat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.jobagent.modules.chat.entity.ChatReadReceipt;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 已读位点数据访问。
 *
 * <p>多端一致的核心是这条 upsert：read_seq 用 GREATEST 取 max，
 * 手机读到 100 后 PC 停留在 95 的页面再上报，位点也不会倒退。
 */
@Mapper
public interface ChatReadReceiptMapper extends BaseMapper<ChatReadReceipt> {

    @Insert("""
            INSERT INTO chat_read_receipt(user_id, conversation_id, read_seq, update_time)
            VALUES(#{userId}, #{conversationId}, #{seq}, NOW())
            ON DUPLICATE KEY UPDATE
              read_seq = GREATEST(read_seq, VALUES(read_seq)),
              update_time = VALUES(update_time)
            """)
    int upsertReadSeq(@Param("userId") long userId,
                      @Param("conversationId") long conversationId,
                      @Param("seq") long seq);

    @Select("SELECT COALESCE(MAX(read_seq), 0) FROM chat_read_receipt WHERE user_id = #{userId}")
    long selectAccountMaxRead(@Param("userId") long userId);

    /** 该用户所有会话的位点快照（delta 响应里回带 readReceipts 用） */
    @Select("""
            SELECT conversation_id, read_seq FROM chat_read_receipt
             WHERE user_id = #{userId} AND update_time > #{since}
            """)
    List<ChatReadReceipt> selectUpdatedAfter(@Param("userId") long userId,
                                             @Param("since") java.time.LocalDateTime since);
}
