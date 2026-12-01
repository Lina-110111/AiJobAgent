package com.campus.jobagent.modules.scheduler.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.jobagent.modules.scheduler.entity.SysScheduleLog;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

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

    /**
     * 统计区间内的任务执行次数与失败次数（供日志中心概览使用）。
     */
    @Select("""
            SELECT COUNT(*)                                                        AS total,
                   COALESCE(SUM(CASE WHEN status = 'FAILED' THEN 1 ELSE 0 END), 0) AS fail
            FROM sys_schedule_log
            WHERE start_time >= #{begin} AND start_time < #{end}
            """)
    Map<String, Object> stats(@Param("begin") LocalDateTime begin, @Param("end") LocalDateTime end);
}