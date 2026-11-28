package com.campus.jobagent.modules.log.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 操作日志（接口审计），映射表 {@code sys_operation_log}。
 * 由 {@code OperationLogAspect} 统一采集所有 Controller 请求写入。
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
}
