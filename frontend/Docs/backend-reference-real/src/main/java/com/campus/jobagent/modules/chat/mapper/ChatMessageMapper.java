package com.campus.jobagent.modules.chat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.jobagent.modules.chat.entity.ChatMessage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 消息表数据访问。
 *
 * <p>只写"游标语义"相关的查询，普通 CRUD 走 MyBatis-Plus BaseMapper。
 */
@Mapper
public interface ChatMessageMapper extends BaseMapper<ChatMessage> {

    /** 会话内最大 seq，seq 计数器冷启动初始化用 */
    @Select("SELECT COALESCE(MAX(seq), 0) FROM chat_message WHERE conversation_id = #{conversationId}")
    long selectMaxSeq(@Param("conversationId") long conversationId);

    /**
     * 会话内 seq > cursor 的增量消息。
     * 走 uk_conv_seq(conversation_id, seq)，等值前缀 + 范围，天然按 seq 有序。
     */
    @Select("SELECT * FROM chat_message WHERE conversation_id = #{conversationId} AND seq > #{cursor}"
            + " ORDER BY seq ASC LIMIT #{limit}")
    List<ChatMessage> selectDelta(@Param("conversationId") long conversationId,
                                  @Param("cursor") long cursor,
                                  @Param("limit") int limit);

    /**
     * 兼容旧前端的按消息 id 补拉（afterId）：全局 id 只作排序，不作游标。
     */
    @Select("SELECT * FROM chat_message WHERE conversation_id = #{conversationId} AND id > #{afterId}"
            + " ORDER BY id ASC LIMIT #{limit}")
    List<ChatMessage> selectAfterId(@Param("conversationId") long conversationId,
                                    @Param("afterId") long afterId,
                                    @Param("limit") int limit);

    /** 上滑加载更早消息：seq < 游标，倒序取一页后再由服务层翻正 */
    @Select("SELECT * FROM chat_message WHERE conversation_id = #{conversationId} AND seq < #{beforeSeq}"
            + " ORDER BY seq DESC LIMIT #{limit}")
    List<ChatMessage> selectBeforeSeq(@Param("conversationId") long conversationId,
                                      @Param("beforeSeq") long beforeSeq,
                                      @Param("limit") int limit);

    /** 最近一页（倒序取，服务层翻正后返回给前端升序） */
    @Select("SELECT * FROM chat_message WHERE conversation_id = #{conversationId}"
            + " ORDER BY seq DESC LIMIT #{limit}")
    List<ChatMessage> selectLatestPage(@Param("conversationId") long conversationId,
                                       @Param("limit") int limit);

    /** 幂等命中查询：批量补发遇到 uk_client_msg_id 冲突时，按原消息返回成功 */
    @Select("SELECT * FROM chat_message WHERE client_msg_id = #{clientMsgId} LIMIT 1")
    ChatMessage selectByClientMsgId(@Param("clientMsgId") String clientMsgId);
}
