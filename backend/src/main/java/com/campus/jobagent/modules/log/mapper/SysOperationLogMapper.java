package com.campus.jobagent.modules.log.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.jobagent.modules.log.entity.SysOperationLog;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

@Mapper
public interface SysOperationLogMapper extends BaseMapper<SysOperationLog> {

    @Select("""
            SELECT * FROM sys_operation_log
            WHERE (#{module} IS NULL OR module = #{module})
              AND (#{status} IS NULL OR status = #{status})
            ORDER BY id DESC
            LIMIT #{offset}, #{size}
            """)
    List<SysOperationLog> page(@Param("module") String module,
                               @Param("status") Integer status,
                               @Param("offset") long offset,
                               @Param("size") int size);

    @Select("""
            SELECT COUNT(*) FROM sys_operation_log
            WHERE (#{module} IS NULL OR module = #{module})
              AND (#{status} IS NULL OR status = #{status})
            """)
    long count(@Param("module") String module, @Param("status") Integer status);

    @Delete("DELETE FROM sys_operation_log WHERE create_time < #{before}")
    int deleteBefore(@Param("before") java.time.LocalDateTime before);
}
