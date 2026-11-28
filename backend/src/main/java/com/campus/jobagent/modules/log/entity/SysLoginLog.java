package com.campus.jobagent.modules.log.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 登录日志（登录行为审计），映射表 {@code sys_login_log}。
 */
@Data
@TableName("sys_login_log")
public class SysLoginLog implements Serializable {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long userId;

    /** 登录账号 / 手机号 / 邮箱 */
    private String username;

    /** PASSWORD / SMS / EMAIL */
    private String loginType;

    /** 1 成功 / 0 失败 */
    private Integer status;

    private String failReason;

    private String clientIp;

    private String userAgent;

    private LocalDateTime loginTime;
}
