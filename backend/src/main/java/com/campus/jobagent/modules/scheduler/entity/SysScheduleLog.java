package com.campus.jobagent.modules.scheduler.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 定时任务执行日志。
 */
@Data
@TableName("sys_schedule_log")
public class SysScheduleLog implements Serializable {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 任务名 */
    private String taskName;

    /** 触发表达式 */
    private String cronExpr;

    private LocalDateTime startTime;

    private LocalDateTime endTime;

    /** 耗时（毫秒） */
    private Long costMs;

    /** SUCCESS / FAILED */
    private String status;

    /** 结果说明或异常信息 */
    private String message;

    private LocalDateTime createTime;
}
