package com.campus.jobagent.modules.scheduler.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.jobagent.modules.scheduler.entity.SysScheduleLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;

/**
 * 定时任务日志 Mapper。
 */
@Mapper
public interface SysScheduleLogMapper extends BaseMapper<SysScheduleLog> {

    @Select("""
            SELECT * FROM sys_schedule_log
            ORDER BY id DESC
            LIMIT #{offset}, #{size}
            """)
    List<SysScheduleLog> page(@Param("offset") int offset, @Param("size") int size);

    @Select("SELECT COUNT(*) FROM sys_schedule_log")
    long countAll();
}