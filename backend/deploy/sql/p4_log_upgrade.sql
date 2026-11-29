-- =====================================================================
-- P4 日志体系：登录日志 + 操作日志建表脚本（增量，可重复执行）
-- 执行方式：mysql -u root -p job_agent < p4_log_upgrade.sql
-- 说明：字段与 deploy/sql/schema.sql 中的定义保持一致，仅做 IF NOT EXISTS 补建，
--       不改动任何已有表，也不删除数据。老库补表、新库重复执行都安全。
-- =====================================================================

-- 登录日志
CREATE TABLE IF NOT EXISTS `sys_login_log`
(
    `id`          BIGINT      NOT NULL AUTO_INCREMENT,
    `user_id`     BIGINT               DEFAULT NULL,
    `username`    VARCHAR(32) NOT NULL,
    `login_type`  VARCHAR(16) NOT NULL DEFAULT 'PASSWORD' COMMENT 'PASSWORD/SMS/EMAIL',
    `status`      TINYINT     NOT NULL COMMENT '1成功 0失败',
    `fail_reason` VARCHAR(128)         DEFAULT NULL,
    `client_ip`   VARCHAR(64)          DEFAULT NULL,
    `user_agent`  VARCHAR(255)         DEFAULT NULL,
    `login_time`  DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_username_time` (`username`, `login_time`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COMMENT = '登录日志';

-- 操作日志（接口审计）
CREATE TABLE IF NOT EXISTS `sys_operation_log`
(
    `id`             BIGINT      NOT NULL AUTO_INCREMENT,
    `user_id`        BIGINT               DEFAULT NULL,
    `username`       VARCHAR(32)          DEFAULT NULL,
    `role_code`      VARCHAR(20)          DEFAULT NULL,
    `module`         VARCHAR(64)          DEFAULT NULL COMMENT '模块名',
    `operation`      VARCHAR(128)         DEFAULT NULL COMMENT '操作描述',
    `method`         VARCHAR(255)         DEFAULT NULL COMMENT '方法全名',
    `request_uri`    VARCHAR(255)         DEFAULT NULL,
    `http_method`    VARCHAR(8)           DEFAULT NULL,
    `request_params` TEXT,
    `client_ip`      VARCHAR(64)          DEFAULT NULL,
    `status`         TINYINT     NOT NULL DEFAULT 1 COMMENT '1成功 0失败',
    `error_msg`      VARCHAR(512)         DEFAULT NULL,
    `cost_ms`        BIGINT               DEFAULT NULL,
    `create_time`    DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_user_time` (`user_id`, `create_time`),
    KEY `idx_module_time` (`module`, `create_time`)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COMMENT = '操作日志（审计）';
