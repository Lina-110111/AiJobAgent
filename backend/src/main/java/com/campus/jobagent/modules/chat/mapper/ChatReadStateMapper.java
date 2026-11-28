package com.campus.jobagent.modules.chat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.jobagent.modules.chat.entity.ChatReadState;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface ChatReadStateMapper extends BaseMapper<ChatReadState> {

    /**
     * 已读游标只能前进，不能因为旧设备上报较小值而后退。
     */
    @Insert("""
            INSERT INTO chat_read_state
                (conversation_id, user_id, last_read_message_id, update_time)
            VALUES
                (#{conversationId}, #{userId}, #{lastReadMessageId}, CURRENT_TIMESTAMP)
            ON DUPLICATE KEY UPDATE
                last_read_message_id = GREATEST(last_read_message_id, VALUES(last_read_message_id)),
                update_time = CURRENT_TIMESTAMP
            """)
    int upsert(@Param("conversationId") Long conversationId,
               @Param("userId") Long userId,
               @Param("lastReadMessageId") Long lastReadMessageId);
}
