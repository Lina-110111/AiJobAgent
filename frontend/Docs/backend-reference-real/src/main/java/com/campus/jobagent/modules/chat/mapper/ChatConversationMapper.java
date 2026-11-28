package com.campus.jobagent.modules.chat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.jobagent.modules.chat.dto.ChatConversationVO;
import com.campus.jobagent.modules.chat.entity.ChatConversation;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.util.List;

/**
 * 会话与成员数据访问。
 *
 * <p>成员表读写都放这里（同属"会话"这一聚合），避免为一张小表再开一个 Mapper。
 */
@Mapper
public interface ChatConversationMapper extends BaseMapper<ChatConversation> {

    /** 成员校验：读扩散下每条读/写路径都要过它 */
    @Select("SELECT COUNT(1) FROM chat_conversation_member WHERE conversation_id = #{conversationId} AND user_id = #{userId}")
    int existsMember(@Param("conversationId") long conversationId, @Param("userId") long userId);

    @Select("SELECT user_id FROM chat_conversation_member WHERE conversation_id = #{conversationId}")
    List<Long> selectMemberIds(@Param("conversationId") long conversationId);

    @Select("SELECT conversation_id FROM chat_conversation_member WHERE user_id = #{userId}")
    List<Long> selectConversationIds(@Param("userId") long userId);

    @Insert("INSERT IGNORE INTO chat_conversation_member(conversation_id, user_id) VALUES(#{conversationId}, #{userId})")
    int insertMemberIgnore(@Param("conversationId") long conversationId, @Param("userId") long userId);

    @Delete("DELETE FROM chat_conversation_member WHERE conversation_id = #{conversationId} AND user_id = #{userId}")
    int deleteMember(@Param("conversationId") long conversationId, @Param("userId") long userId);

    /**
     * 用户的会话列表（前端 /chat/conversations）。
     *
     * <p>未读数 = GREATEST(latest_seq - read_seq, 0) 推导，不读计数器列；
     * AI 会话未读恒 0（AI 回复不该打扰用户）。
     * 对方在线状态由服务层查在线注册表后填充，SQL 不掺和。
     */
    @Select("""
            SELECT c.id,
                   c.type,
                   c.title,
                   c.ai,
                   c.latest_seq                                                   AS seq,
                   COALESCE((SELECT uu.real_name FROM chat_conversation_member m2
                               JOIN sys_user uu ON uu.id = m2.user_id
                              WHERE m2.conversation_id = c.id AND m2.user_id <> #{userId}
                              LIMIT 1), c.title)                                AS peerName,
                   COALESCE((SELECT uu.role_code FROM chat_conversation_member m2
                               JOIN sys_user uu ON uu.id = m2.user_id
                              WHERE m2.conversation_id = c.id AND m2.user_id <> #{userId}
                              LIMIT 1), '')                                      AS peerRole,
                   (SELECT m3.user_id FROM chat_conversation_member m3
                              WHERE m3.conversation_id = c.id AND m3.user_id <> #{userId}
                              LIMIT 1)                                           AS peerId,
                   CASE WHEN c.ai = 1 THEN 0 ELSE
                        GREATEST(c.latest_seq - COALESCE(r.read_seq, 0), 0) END  AS unread,
                   lm.content                                                    AS lastMessage,
                   lm.create_time                                                AS lastTime
              FROM chat_conversation_member m
              JOIN chat_conversation c ON c.id = m.conversation_id AND c.deleted = 0
              LEFT JOIN chat_read_receipt r ON r.conversation_id = c.id AND r.user_id = #{userId}
              LEFT JOIN chat_message lm ON lm.conversation_id = c.id AND lm.seq = c.latest_seq
             WHERE m.user_id = #{userId}
             ORDER BY COALESCE(lm.create_time, c.update_time) DESC
            """)
    List<ChatConversationVO> selectConversationList(@Param("userId") long userId);

    /** 发送后把会话最新游标推进（取 max，乱序提交也不会倒退） */
    @Update("UPDATE chat_conversation SET latest_seq = GREATEST(latest_seq, #{seq}) WHERE id = #{conversationId}")
    int advanceLatestSeq(@Param("conversationId") long conversationId, @Param("seq") long seq);
}
