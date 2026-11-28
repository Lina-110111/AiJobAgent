package com.campus.jobagent.modules.user.mapper;

import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

@Mapper
public interface SysRoleMapper {

    /** 查询角色编码是否已存在（包含停用角色）。 */
    @Select("SELECT COUNT(*) FROM sys_role WHERE role_code = #{roleCode}")
    long countByCode(@Param("roleCode") String roleCode);

    /** 新增启用状态的角色，初始不关联任何权限。 */
    @Insert("INSERT INTO sys_role (role_code, role_name, description, status) " +
            "VALUES (#{roleCode}, #{roleName}, #{description}, 1)")
    int insertRole(@Param("roleCode") String roleCode,
                   @Param("roleName") String roleName,
                   @Param("description") String description);

    /**
     * 统计使用该角色的用户数。
     * 同时检查 sys_user.role_code 和 sys_user_role，避免两套角色数据不一致时误删。
     */
    @Select("""
            SELECT COUNT(*) FROM (
                SELECT id AS user_id FROM sys_user WHERE role_code = #{roleCode}
                UNION
                SELECT user_id FROM sys_user_role WHERE role_id = #{roleId}
            ) role_users
            """)
    long countRoleUsers(@Param("roleCode") String roleCode, @Param("roleId") Long roleId);

    /** 清理角色与用户的关联；仅在已确认没有用户使用时调用。 */
    @Delete("DELETE FROM sys_user_role WHERE role_id = #{roleId}")
    int deleteRoleUserLinks(@Param("roleId") Long roleId);

    /** 删除角色记录。 */
    @Delete("DELETE FROM sys_role WHERE id = #{roleId}")
    int deleteRole(@Param("roleId") Long roleId);
}
