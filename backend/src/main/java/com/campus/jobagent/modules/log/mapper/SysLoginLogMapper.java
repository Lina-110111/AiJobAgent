package com.campus.jobagent.modules.log.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.jobagent.modules.log.entity.SysLoginLog;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface SysLoginLogMapper extends BaseMapper<SysLoginLog> {

    @Select("""
            SELECT * FROM sys_login_log
            WHERE (#{username} IS NULL OR username LIKE CONCAT('%', #{username}, '%'))
              AND (#{loginType} IS NULL OR login_type = #{loginType})
              AND (#{status} IS NULL OR status = #{status})
            ORDER BY id DESC
            LIMIT #{offset}, #{size}
            """)
    List<SysLoginLog> page(@Param("username") String username,
                           @Param("loginType") String loginType,
                           @Param("status") Integer status,
                           @Param("offset") long offset,
                           @Param("size") int size);

    @Select("""
            SELECT COUNT(*) FROM sys_login_log
            WHERE (#{username} IS NULL OR username LIKE CONCAT('%', #{username}, '%'))
              AND (#{loginType} IS NULL OR login_type = #{loginType})
              AND (#{status} IS NULL OR status = #{status})
            """)
    long count(@Param("username") String username,
               @Param("loginType") String loginType,
               @Param("status") Integer status);

    /** 清理 login_time 早于指定时间的记录，返回删除行数 */
    @Delete("DELETE FROM sys_login_log WHERE login_time < #{before}")
    int deleteBefore(@Param("before") java.time.LocalDateTime before);
}
