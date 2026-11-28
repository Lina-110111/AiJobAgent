-- =====================================================================
-- 聊天模块建表脚本（群发 / 多端同步 / 离线批量写入）
-- 方案依据：前端工程 Docs/A2-群发与多端同步选型方案.md、A3-离线消息批量写入与多端实时同步方案.md
-- 设计要点：
--   1. 读扩散：一条消息在 chat_message 里只有 1 行，不按成员复制；
--   2. seq：会话内单调递增序号（多端同步游标），由 Redis INCR 分配，uk_conv_seq 兜底；
--   3. client_msg_id 唯一键：离线批量补发的幂等基础，缺它会导致重复消息入库；
--   4. 已读位点表按「用户×会话」存一份，GREATEST 合并，替代 unread 计数器
--      （计数器在多端下会重复累加，这是本表要修掉的既有缺陷）。
-- =====================================================================

CREATE TABLE IF NOT EXISTS `chat_conversation` (
  `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `type`         VARCHAR(20)     NOT NULL COMMENT 'DIRECT 一对一 / AI_INTERVIEW AI面试 / POLICY_QA 政策问答 / GROUP 群聊',
  `title`        VARCHAR(100)    NOT NULL DEFAULT '' COMMENT '会话标题',
  `ai`           TINYINT         NOT NULL DEFAULT 0 COMMENT '是否 AI 会话（1=是，消息不进未读累加）',
  `latest_seq`   BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '会话内最新 seq（冗余，列表页算未读用）',
  `create_time`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  `update_time`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  `deleted`      TINYINT         NOT NULL DEFAULT 0,
  PRIMARY KEY (`id`),
  KEY `idx_type` (`type`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='聊天会话';

CREATE TABLE IF NOT EXISTS `chat_conversation_member` (
  `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `conversation_id` BIGINT UNSIGNED NOT NULL,
  `user_id`         BIGINT UNSIGNED NOT NULL,
  `create_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_conv_user` (`conversation_id`, `user_id`),
  KEY `idx_user` (`user_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='会话成员（读扩散下唯一按用户预写的关系数据）';

CREATE TABLE IF NOT EXISTS `chat_message` (
  `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `conversation_id` BIGINT UNSIGNED NOT NULL,
  `seq`             BIGINT UNSIGNED NOT NULL COMMENT '会话内单调递增序号，同步游标',
  `sender_id`       BIGINT UNSIGNED NOT NULL,
  `sender_name`     VARCHAR(64)     NOT NULL DEFAULT '',
  `receiver_id`     BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT 'DIRECT 为对方；群/AI 会话为 0',
  `content`         TEXT            NOT NULL,
  `msg_type`        VARCHAR(20)     NOT NULL DEFAULT 'TEXT',
  `client_msg_id`   VARCHAR(64)     NULL COMMENT '客户端幂等键',
  `ai`              TINYINT         NOT NULL DEFAULT 0,
  `create_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_conv_seq` (`conversation_id`, `seq`),
  UNIQUE KEY `uk_client_msg_id` (`client_msg_id`),
  KEY `idx_conv_id` (`conversation_id`, `id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='聊天消息（读扩散：单行存储，不按成员复制）';

CREATE TABLE IF NOT EXISTS `chat_read_receipt` (
  `id`              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
  `user_id`         BIGINT UNSIGNED NOT NULL,
  `conversation_id` BIGINT UNSIGNED NOT NULL,
  `read_seq`        BIGINT UNSIGNED NOT NULL DEFAULT 0 COMMENT '已读到的 seq；未读数 = latest_seq - read_seq 推导',
  `update_time`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_conv` (`user_id`, `conversation_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='已读位点（按用户×会话存一份，GREATEST 合并，多端一致）';
