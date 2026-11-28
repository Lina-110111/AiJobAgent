package com.campus.jobagent.modules.user.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

/**
 * 保存某角色的权限分配请求。
 * permissionCodes 是该角色最终拥有的全部权限码，后端按这份列表全量覆盖关联；空列表表示清空。
 */
@Schema(description = "角色权限分配请求")
public record RolePermissionUpdateRequest(
        @Schema(description = "权限码列表，全量覆盖该角色现有权限")
        List<String> permissionCodes
) {
}
