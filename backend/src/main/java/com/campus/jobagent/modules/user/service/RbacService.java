package com.campus.jobagent.modules.user.service;

import com.campus.jobagent.common.api.ResultCode;
import com.campus.jobagent.common.exception.BizException;
import com.campus.jobagent.modules.user.dto.RolePermVO;
import com.campus.jobagent.modules.user.mapper.SysPermissionMapper;
import com.campus.jobagent.modules.user.mapper.SysRoleMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * RBAC 查询服务：把数据库里的角色、权限关联整理成前端可直接渲染的结构。
 */
@Service
@RequiredArgsConstructor
public class RbacService {

    private static final Set<String> SYSTEM_ROLE_CODES =
            Set.of("STUDENT", "COUNSELOR", "HR", "COLLEGE_ADMIN");

    private final SysPermissionMapper sysPermissionMapper;
    private final SysRoleMapper sysRoleMapper;

    /**
     * 角色-权限矩阵：数据库返回的是扁平的 (角色, 权限) 行，
     * 这里按角色聚合，一个角色一条记录。
     */
    public List<RolePermVO> rolePermissionMatrix() {
        Map<String, RolePermVO> grouped = new LinkedHashMap<>();
        for (Map<String, Object> row : sysPermissionMapper.findRolePermRows()) {
            String roleCode = asText(row.get("roleCode"));
            String roleName = asText(row.get("roleName"));
            String permCode = asText(row.get("permCode"));
            if (roleCode == null || roleCode.isEmpty()) {
                continue;
            }
            RolePermVO vo = grouped.computeIfAbsent(
                    roleCode, code -> new RolePermVO(code, roleName, new ArrayList<>()));
            if (permCode != null && !permCode.isEmpty() && !vo.permissions().contains(permCode)) {
                vo.permissions().add(permCode);
            }
        }
        return new ArrayList<>(grouped.values());
    }

    private String asText(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    /**
     * 全量覆盖某角色的权限关联。
     * @param roleCode        角色编码
     * @param permissionCodes 该角色最终拥有的全部权限码，空列表表示清空
     * @return 保存后的最新角色-权限矩阵
     */
    @Transactional(rollbackFor = Exception.class)
    public List<RolePermVO> updateRolePermissions(String roleCode, List<String> permissionCodes) {
        if (roleCode == null || roleCode.isBlank()) {
            throw BizException.of(ResultCode.PARAM_INVALID, "角色编码不能为空");
        }

        String normalizedRoleCode = roleCode.trim();
        Long roleId = sysPermissionMapper.selectRoleIdByCode(normalizedRoleCode);
        if (roleId == null) {
            throw BizException.of(ResultCode.NOT_FOUND, "角色不存在或已停用");
        }

        // 去空、去重、去空格，保持提交顺序
        List<String> codes = permissionCodes == null ? List.of()
                : permissionCodes.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(code -> !code.isEmpty())
                .distinct()
                .toList();

        // 防止把院系管理员的用户管理权限全部拿掉，导致后台无人能管权限
        if ("COLLEGE_ADMIN".equals(normalizedRoleCode) && !codes.contains("user:manage")) {
            throw BizException.of(ResultCode.BUSINESS_ERROR, "院系管理员必须保留「用户管理」权限");
        }

        List<Long> permIds = codes.isEmpty()
                ? List.of()
                : sysPermissionMapper.selectPermIdsByCodes(codes);
        if (permIds.size() != codes.size()) {
            throw BizException.of(ResultCode.PARAM_INVALID, "包含无效的权限码");
        }

        sysPermissionMapper.deleteRolePermissions(roleId);
        if (!permIds.isEmpty()) {
            sysPermissionMapper.insertRolePermissions(roleId, permIds);
        }
        return rolePermissionMatrix();
    }

    /**
     * 新增角色，初始不关联任何权限。
     */
    @Transactional(rollbackFor = Exception.class)
    public RolePermVO createRole(String roleCode, String roleName, String description) {
        String normalizedRoleCode = roleCode == null ? "" : roleCode.trim();
        if (!normalizedRoleCode.matches("[A-Z][A-Z0-9_]*")) {
            throw BizException.of(ResultCode.PARAM_INVALID,
                    "角色编码须以大写字母开头，只能含大写字母、数字、下划线");
        }
        if (normalizedRoleCode.length() > 32) {
            throw BizException.of(ResultCode.PARAM_INVALID, "角色编码长度不能超过 32 个字符");
        }

        String normalizedRoleName = roleName == null ? "" : roleName.trim();
        if (normalizedRoleName.isEmpty()) {
            throw BizException.of(ResultCode.PARAM_INVALID, "角色名称不能为空");
        }
        if (normalizedRoleName.length() > 64) {
            throw BizException.of(ResultCode.PARAM_INVALID, "角色名称长度不能超过 64 个字符");
        }

        String normalizedDescription = description == null ? null : description.trim();
        if (normalizedDescription != null && normalizedDescription.length() > 255) {
            throw BizException.of(ResultCode.PARAM_INVALID, "角色描述长度不能超过 255 个字符");
        }

        if (sysRoleMapper.countByCode(normalizedRoleCode) > 0) {
            throw BizException.of(ResultCode.BUSINESS_ERROR, "角色编码已存在");
        }

        try {
            sysRoleMapper.insertRole(normalizedRoleCode, normalizedRoleName, normalizedDescription);
        } catch (DuplicateKeyException e) {
            // 并发创建同一编码时由数据库唯一约束兜底。
            throw BizException.of(ResultCode.BUSINESS_ERROR, "角色编码已存在");
        }

        return new RolePermVO(normalizedRoleCode, normalizedRoleName, new ArrayList<>());
    }

    /**
     * 删除无用户使用的自定义角色，并返回删除后的最新权限矩阵。
     */
    @Transactional(rollbackFor = Exception.class)
    public List<RolePermVO> deleteRole(String roleCode) {
        if (roleCode == null || roleCode.isBlank()) {
            throw BizException.of(ResultCode.PARAM_INVALID, "角色编码不能为空");
        }

        String normalizedRoleCode = roleCode.trim();
        Long roleId = sysPermissionMapper.selectRoleIdByCode(normalizedRoleCode);
        if (roleId == null) {
            throw BizException.of(ResultCode.NOT_FOUND, "角色不存在或已停用");
        }
        if (SYSTEM_ROLE_CODES.contains(normalizedRoleCode)) {
            throw BizException.of(ResultCode.BUSINESS_ERROR, "系统内置角色不能删除");
        }
        if (sysRoleMapper.countRoleUsers(normalizedRoleCode, roleId) > 0) {
            throw BizException.of(ResultCode.BUSINESS_ERROR, "该角色仍有用户，不能删除");
        }

        sysRoleMapper.deleteRoleUserLinks(roleId);
        sysPermissionMapper.deleteRolePermissions(roleId);
        if (sysRoleMapper.deleteRole(roleId) == 0) {
            throw BizException.of(ResultCode.NOT_FOUND, "角色不存在或已停用");
        }
        return rolePermissionMatrix();
    }
}
