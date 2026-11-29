package com.campus.jobagent.modules.audit.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 登录日志，映射表 {@code sys_login_log}。
 *
 * <p>由 {@code LoginLogAspect} 采集密码/短信/邮箱三种登录方式，
 * 成功与失败都记，失败记录原因，用于登录安全审计与异常登录排查。
 */
@Data
@TableName("sys_login_log")
public class SysLoginLog implements Serializable {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    private String username;

    /** 登录方式：PASSWORD / SMS / EMAIL */
    private String loginType;

    /** 1 成功 / 0 失败 */
    private Integer status;

    /** 失败原因（成功时为空） */
    private String failReason;

    private String clientIp;

    private String userAgent;

    private LocalDateTime loginTime;

    /**
     * 请求链路 ID：不入库，仅用于写审计文件时串联日志。
     */
    @TableField(exist = false)
    private String traceId;
}
