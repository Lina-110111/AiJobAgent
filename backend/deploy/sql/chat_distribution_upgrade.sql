-- 分发与扩展功能增量升级脚本：不删除已有聊天数据。

CREATE TABLE IF NOT EXISTS `chat_conversation_member` (
    `id`              BIGINT      NOT NULL AUTO_INCREMENT,
    `conversation_id` BIGINT      NOT NULL,
    `user_id`         BIGINT      NOT NULL,
    `member_role`     VARCHAR(20) NOT NULL DEFAULT 'MEMBER',
    `joined_at`       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `status`          TINYINT     NOT NULL DEFAULT 1,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_conversation_user` (`conversation_id`, `user_id`),
    KEY `idx_user_conversation` (`user_id`, `conversation_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '群聊成员表';

CREATE TABLE IF NOT EXISTS `chat_read_state` (
    `id`                    BIGINT   NOT NULL AUTO_INCREMENT,
    `conversation_id`       BIGINT   NOT NULL,
    `user_id`               BIGINT   NOT NULL,
    `last_read_message_id`  BIGINT   NOT NULL DEFAULT 0,
    `update_time`           DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_conversation_user` (`conversation_id`, `user_id`),
    KEY `idx_user_conversation` (`user_id`, `conversation_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '账号级会话已读游标';
