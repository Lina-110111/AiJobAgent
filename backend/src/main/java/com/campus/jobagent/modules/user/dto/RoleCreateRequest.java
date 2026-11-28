package com.campus.jobagent.modules.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * 新增角色请求。
 */
@Schema(description = "新增角色请求")
public record RoleCreateRequest(
        @Schema(description = "角色编码，大写字母开头，字母/数字/下划线", example = "INTERN")
        String roleCode,

        @Schema(description = "角色名称", example = "实习生")
        String roleName,

        @Schema(description = "角色描述，可选", example = "用于管理实习岗位")
        String description
) {
}
