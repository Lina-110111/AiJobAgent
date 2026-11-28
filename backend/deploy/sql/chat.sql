-- -------------------------------------------------------------
-- 9. 聊天会话表（学生 ↔ 辅导员 / 学生 ↔ AI）
-- -------------------------------------------------------------
DROP TABLE IF EXISTS `chat_conversation`;
CREATE TABLE `chat_conversation` (
    `id`               BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
    `conversation_key` VARCHAR(64) NOT NULL COMMENT '会话唯一键：DIRECT:小id:大id / AI_INTERVIEW:userId / POLICY_QA:userId',
    `type`             VARCHAR(20) NOT NULL COMMENT 'DIRECT 一对一 / GROUP 群聊 / AI_INTERVIEW AI面试 / POLICY_QA 政策问答',
    `participant_a_id` BIGINT      NOT NULL COMMENT '参与者A（AI 会话固定为当前用户）',
    `participant_b_id` BIGINT      NOT NULL DEFAULT 0 COMMENT '参与者B（AI 会话固定为 0）',
    `title`            VARCHAR(64)          DEFAULT NULL COMMENT '会话标题',
    `last_message`     VARCHAR(255)         DEFAULT NULL COMMENT '最后一条消息摘要',
    `last_time`        DATETIME             DEFAULT NULL COMMENT '最后消息时间',
    `create_time`      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time`      DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    `deleted`          TINYINT     NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_conversation_key` (`conversation_key`),
    KEY `idx_a_time` (`participant_a_id`, `last_time`),
    KEY `idx_b_time` (`participant_b_id`, `last_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '聊天会话表';

-- -------------------------------------------------------------
-- 10. 聊天消息表（生产者入队 → 消费者落库 → WebSocket 推送）
-- -------------------------------------------------------------
DROP TABLE IF EXISTS `chat_message`;
CREATE TABLE `chat_message` (
    `id`              BIGINT       NOT NULL AUTO_INCREMENT,
    `conversation_id` BIGINT       NOT NULL COMMENT '会话ID',
    `sender_id`       BIGINT       NOT NULL COMMENT '发送者，0 表示 AI 助手',
    `receiver_id`     BIGINT       NOT NULL DEFAULT 0 COMMENT '接收者，0 表示 AI 助手',
    `content`         TEXT         NOT NULL COMMENT '消息正文',
    `msg_type`        VARCHAR(16)  NOT NULL DEFAULT 'TEXT' COMMENT 'TEXT / AI',
    `client_msg_id`   VARCHAR(64)           DEFAULT NULL COMMENT '客户端消息ID（幂等去重）',
    `read_flag`       TINYINT      NOT NULL DEFAULT 0 COMMENT '0未读 1已读',
    `create_time`     DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `deleted`         TINYINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_client_msg` (`client_msg_id`),
    KEY `idx_conversation` (`conversation_id`, `id`),
    KEY `idx_receiver_read` (`receiver_id`, `read_flag`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '聊天消息表';

-- -------------------------------------------------------------
-- 11. 群聊成员表
-- -------------------------------------------------------------
DROP TABLE IF EXISTS `chat_conversation_member`;
CREATE TABLE `chat_conversation_member` (
    `id`              BIGINT      NOT NULL AUTO_INCREMENT,
    `conversation_id` BIGINT      NOT NULL,
    `user_id`         BIGINT      NOT NULL,
    `member_role`     VARCHAR(20) NOT NULL DEFAULT 'MEMBER' COMMENT 'OWNER / MEMBER',
    `joined_at`       DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `status`          TINYINT     NOT NULL DEFAULT 1 COMMENT '1有效 / 0已移除',
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_conversation_user` (`conversation_id`, `user_id`),
    KEY `idx_user_conversation` (`user_id`, `conversation_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '群聊成员表';

-- -------------------------------------------------------------
-- 12. 账号级已读游标
-- -------------------------------------------------------------
DROP TABLE IF EXISTS `chat_read_state`;
CREATE TABLE `chat_read_state` (
    `id`                    BIGINT   NOT NULL AUTO_INCREMENT,
    `conversation_id`       BIGINT   NOT NULL,
    `user_id`               BIGINT   NOT NULL,
    `last_read_message_id`  BIGINT   NOT NULL DEFAULT 0,
    `update_time`           DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_conversation_user` (`conversation_id`, `user_id`),
    KEY `idx_user_conversation` (`user_id`, `conversation_id`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '账号级会话已读游标';
