-- =============================================================
--  第 12 周增量升级脚本（定时器 / 埋点 / 日志审计）
--  执行方式：mysql -uroot -p < week12_upgrade.sql
-- =============================================================
USE `job_agent`;

-- 1. 定时任务执行日志
CREATE TABLE IF NOT EXISTS `sys_schedule_log` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT,
    `task_name`   VARCHAR(64)  NOT NULL COMMENT '任务名',
    `cron_expr`   VARCHAR(64)           DEFAULT NULL COMMENT '触发表达式',
    `start_time`  DATETIME     NOT NULL COMMENT '开始时间',
    `end_time`    DATETIME              DEFAULT NULL COMMENT '结束时间',
    `cost_ms`     BIGINT                DEFAULT NULL COMMENT '耗时毫秒',
    `status`      VARCHAR(16)  NOT NULL DEFAULT 'SUCCESS' COMMENT 'SUCCESS/FAILED',
    `message`     VARCHAR(512)          DEFAULT NULL COMMENT '结果或异常信息',
    `create_time` DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_task_time` (`task_name`, `start_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '定时任务执行日志';

-- 2. 用户行为埋点（实时推荐第 1 步）
CREATE TABLE IF NOT EXISTS `user_behavior` (
    `id`           BIGINT       NOT NULL AUTO_INCREMENT,
    `user_id`      BIGINT       NOT NULL COMMENT '用户ID',
    `event_type`   VARCHAR(32)  NOT NULL COMMENT 'VIEW/SEARCH/APPLY/CLICK/STAY',
    `target_type`  VARCHAR(32)           DEFAULT NULL COMMENT 'JOB/POLICY/RESUME',
    `target_id`    BIGINT                DEFAULT NULL COMMENT '目标ID',
    `category`     VARCHAR(64)           DEFAULT NULL COMMENT '岗位类别快照，便于聚合',
    `keywords`     VARCHAR(255)          DEFAULT NULL COMMENT '搜索关键词',
    `stay_seconds` INT                   DEFAULT NULL COMMENT '停留秒数',
    `extra`        VARCHAR(512)          DEFAULT NULL COMMENT '扩展信息',
    `client_ip`    VARCHAR(64)           DEFAULT NULL,
    `event_time`   DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_user_time` (`user_id`, `event_time`),
    KEY `idx_type_time` (`event_type`, `event_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '用户行为埋点';

-- 3. 登录日志
CREATE TABLE IF NOT EXISTS `sys_login_log` (
    `id`          BIGINT       NOT NULL AUTO_INCREMENT,
    `user_id`     BIGINT                DEFAULT NULL,
    `username`    VARCHAR(32)  NOT NULL,
    `login_type`  VARCHAR(16)  NOT NULL DEFAULT 'PASSWORD' COMMENT 'PASSWORD/SMS/EMAIL',
    `status`      TINYINT      NOT NULL COMMENT '1成功 0失败',
    `fail_reason` VARCHAR(128)          DEFAULT NULL,
    `client_ip`   VARCHAR(64)           DEFAULT NULL,
    `user_agent`  VARCHAR(255)          DEFAULT NULL,
    `login_time`  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_username_time` (`username`, `login_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '登录日志';

-- 4. 操作日志（审计）
CREATE TABLE IF NOT EXISTS `sys_operation_log` (
    `id`             BIGINT       NOT NULL AUTO_INCREMENT,
    `user_id`        BIGINT                DEFAULT NULL,
    `username`       VARCHAR(32)           DEFAULT NULL,
    `role_code`      VARCHAR(20)           DEFAULT NULL,
    `module`         VARCHAR(64)           DEFAULT NULL COMMENT '模块名',
    `operation`      VARCHAR(128)          DEFAULT NULL COMMENT '操作描述',
    `method`         VARCHAR(255)          DEFAULT NULL COMMENT '方法全名',
    `request_uri`    VARCHAR(255)          DEFAULT NULL,
    `http_method`    VARCHAR(8)            DEFAULT NULL,
    `request_params` TEXT,
    `client_ip`      VARCHAR(64)           DEFAULT NULL,
    `status`         TINYINT      NOT NULL DEFAULT 1 COMMENT '1成功 0失败',
    `error_msg`      VARCHAR(512)          DEFAULT NULL,
    `cost_ms`        BIGINT                DEFAULT NULL,
    `create_time`    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_user_time` (`user_id`, `create_time`),
    KEY `idx_module_time` (`module`, `create_time`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '操作日志（审计）';