package com.campus.jobagent.modules.audit.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.jobagent.modules.audit.entity.SysOperationLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 操作日志 Mapper：分页查询、计数、统计汇总。
 */
@Mapper
public interface SysOperationLogMapper extends BaseMapper<SysOperationLog> {

    @Select("""
            <script>
            SELECT * FROM sys_operation_log
            <where>
                <if test="module != null and module != ''">AND module = #{module}</if>
                <if test="status != null">AND status = #{status}</if>
                <if test="username != null and username != ''">AND username LIKE CONCAT('%', #{username}, '%')</if>
                <if test="begin != null">AND create_time &gt;= #{begin}</if>
                <if test="end != null">AND create_time &lt; #{end}</if>
            </where>
            ORDER BY id DESC
            LIMIT #{offset}, #{size}
            </script>
            """)
    List<SysOperationLog> page(@Param("module") String module,
                               @Param("status") Integer status,
                               @Param("username") String username,
                               @Param("begin") LocalDateTime begin,
                               @Param("end") LocalDateTime end,
                               @Param("offset") long offset,
                               @Param("size") int size);

    @Select("""
            <script>
            SELECT COUNT(*) FROM sys_operation_log
            <where>
                <if test="module != null and module != ''">AND module = #{module}</if>
                <if test="status != null">AND status = #{status}</if>
                <if test="username != null and username != ''">AND username LIKE CONCAT('%', #{username}, '%')</if>
                <if test="begin != null">AND create_time &gt;= #{begin}</if>
                <if test="end != null">AND create_time &lt; #{end}</if>
            </where>
            </script>
            """)
    long count(@Param("module") String module,
               @Param("status") Integer status,
               @Param("username") String username,
               @Param("begin") LocalDateTime begin,
               @Param("end") LocalDateTime end);

    /**
     * 统计：区间内总操作数、失败数、平均耗时。
     */
    @Select("""
            SELECT COUNT(*)                       AS total,
                   COALESCE(SUM(CASE WHEN status = 0 THEN 1 ELSE 0 END), 0) AS fail,
                   COALESCE(AVG(cost_ms), 0)      AS avg_cost_ms
            FROM sys_operation_log
            WHERE create_time >= #{begin} AND create_time < #{end}
            """)
    Map<String, Object> stats(@Param("begin") LocalDateTime begin, @Param("end") LocalDateTime end);
}
