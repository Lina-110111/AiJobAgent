package com.campus.jobagent.modules.audit.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.jobagent.modules.audit.entity.SysLoginLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 登录日志 Mapper：分页查询、计数、统计汇总。
 */
@Mapper
public interface SysLoginLogMapper extends BaseMapper<SysLoginLog> {

    @Select("""
            <script>
            SELECT * FROM sys_login_log
            <where>
                <if test="username != null and username != ''">AND username LIKE CONCAT('%', #{username}, '%')</if>
                <if test="loginType != null and loginType != ''">AND login_type = #{loginType}</if>
                <if test="status != null">AND status = #{status}</if>
                <if test="begin != null">AND login_time &gt;= #{begin}</if>
                <if test="end != null">AND login_time &lt; #{end}</if>
            </where>
            ORDER BY id DESC
            LIMIT #{offset}, #{size}
            </script>
            """)
    List<SysLoginLog> page(@Param("username") String username,
                           @Param("loginType") String loginType,
                           @Param("status") Integer status,
                           @Param("begin") LocalDateTime begin,
                           @Param("end") LocalDateTime end,
                           @Param("offset") long offset,
                           @Param("size") int size);

    @Select("""
            <script>
            SELECT COUNT(*) FROM sys_login_log
            <where>
                <if test="username != null and username != ''">AND username LIKE CONCAT('%', #{username}, '%')</if>
                <if test="loginType != null and loginType != ''">AND login_type = #{loginType}</if>
                <if test="status != null">AND status = #{status}</if>
                <if test="begin != null">AND login_time &gt;= #{begin}</if>
                <if test="end != null">AND login_time &lt; #{end}</if>
            </where>
            </script>
            """)
    long count(@Param("username") String username,
               @Param("loginType") String loginType,
               @Param("status") Integer status,
               @Param("begin") LocalDateTime begin,
               @Param("end") LocalDateTime end);

    /**
     * 统计：区间内登录总次数、失败次数、去重登录用户数。
     */
    @Select("""
            SELECT COUNT(*)                     AS total,
                   COALESCE(SUM(CASE WHEN status = 0 THEN 1 ELSE 0 END), 0) AS fail,
                   COUNT(DISTINCT CASE WHEN status = 1 THEN username END)   AS success_users
            FROM sys_login_log
            WHERE login_time >= #{begin} AND login_time < #{end}
            """)
    Map<String, Object> stats(@Param("begin") LocalDateTime begin, @Param("end") LocalDateTime end);
}
