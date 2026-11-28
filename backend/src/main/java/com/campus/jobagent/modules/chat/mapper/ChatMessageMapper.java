package com.campus.jobagent.modules.chat.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.jobagent.modules.chat.entity.ChatMessage;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface ChatMessageMapper extends BaseMapper<ChatMessage> {

    /**
     * 批量写入消息。client_msg_id 的唯一索引负责丢弃断线重发产生的重复消息。
     */
    @Insert("""
            <script>
            INSERT IGNORE INTO chat_message
                (conversation_id, sender_id, receiver_id, content, msg_type,
                 client_msg_id, read_flag, create_time, deleted)
            VALUES
            <foreach collection="messages" item="m" separator=",">
                (#{m.conversationId}, #{m.senderId}, #{m.receiverId}, #{m.content},
                 #{m.msgType}, #{m.clientMsgId}, #{m.readFlag}, #{m.createTime}, #{m.deleted})
            </foreach>
            </script>
            """)
    int insertBatch(@Param("messages") List<ChatMessage> messages);
}
