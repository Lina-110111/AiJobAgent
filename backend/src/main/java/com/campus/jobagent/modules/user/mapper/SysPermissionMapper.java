package com.campus.jobagent.modules.user.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

@Mapper
public interface SysPermissionMapper {

    /**
     * 根据用户ID，联查5张RBAC表，返回该用户拥有的所有权限编码。
     * 比如 ["job:view", "resume:view", "internship:apply"]
     */
    @Select("""
            SELECT DISTINCT p.perm_code
            FROM sys_permission p
            JOIN sys_role_permission rp ON p.id = rp.perm_id
            JOIN sys_user_role ur ON rp.role_id = ur.role_id
            WHERE ur.user_id = #{userId} AND p.status = 1
            """)
    List<String> findPermCodesByUserId(Long userId);

    /**
     * 查询全部角色及其权限码（角色-权限矩阵）。
     * 返回列：roleCode / roleName / permCode。
     */
    @Select("""
            SELECT r.role_code AS roleCode, r.role_name AS roleName, p.perm_code AS permCode
            FROM sys_role r
            LEFT JOIN sys_role_permission rp ON rp.role_id = r.id
            LEFT JOIN sys_permission p ON p.id = rp.perm_id AND p.status = 1
            WHERE r.status = 1
            ORDER BY r.id, p.id
            """)
    List<Map<String, Object>> findRolePermRows();

    /** 按角色编码查询启用状态的角色ID；不存在或已停用返回 null。 */
    @Select("SELECT id FROM sys_role WHERE role_code = #{roleCode} AND status = 1 LIMIT 1")
    Long selectRoleIdByCode(@Param("roleCode") String roleCode);

    /** 按权限码集合查询启用状态的权限ID。 */
    @Select("""
            <script>
            SELECT id FROM sys_permission
            WHERE status = 1 AND perm_code IN
            <foreach collection="codes" item="code" open="(" separator="," close=")">
                #{code}
            </foreach>
            </script>
            """)
    List<Long> selectPermIdsByCodes(@Param("codes") List<String> codes);

    /** 删除某角色的全部权限关联（保存前先清旧关联）。 */
    @Delete("DELETE FROM sys_role_permission WHERE role_id = #{roleId}")
    int deleteRolePermissions(@Param("roleId") Long roleId);

    /** 批量写入角色-权限关联。 */
    @Insert("""
            <script>
            INSERT INTO sys_role_permission (role_id, perm_id) VALUES
            <foreach collection="permIds" item="permId" separator=",">
                (#{roleId}, #{permId})
            </foreach>
            </script>
            """)
    int insertRolePermissions(@Param("roleId") Long roleId, @Param("permIds") List<Long> permIds);
}
