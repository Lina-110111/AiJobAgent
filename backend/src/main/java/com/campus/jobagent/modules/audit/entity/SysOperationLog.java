package com.campus.jobagent.modules.audit.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 操作日志（接口审计），映射表 {@code sys_operation_log}。
 *
 * <p>由 {@code OperationLogAspect} 统一采集 Controller 请求写入，
 * 记录“谁在什么时间、从哪里、调用了哪个接口、结果如何、耗时多少”。
 */
@Data
@TableName("sys_operation_log")
public class SysOperationLog implements Serializable {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String username;

    private String roleCode;

    /** 所属模块，如 auth / job / resume */
    private String module;

    /** 操作描述，取自接口 @Operation summary */
    private String operation;

    /** 类名.方法名 */
    private String method;

    private String requestUri;

    private String httpMethod;

    /** 请求参数（脱敏后，截断） */
    private String requestParams;

    private String clientIp;

    /** 1 成功 / 0 失败 */
    private Integer status;

    private String errorMsg;

    /** 耗时（毫秒） */
    private Long costMs;

    private LocalDateTime createTime;

    /**
     * 请求链路 ID：不入库（表结构由 schema.sql 统一定义），仅用于写审计文件时串联日志。
     */
    @TableField(exist = false)
    private String traceId;
}
