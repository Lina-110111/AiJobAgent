package com.campus.jobagent.modules.job.mapper;

import com.campus.jobagent.modules.job.dto.LatestApplyVO;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.util.List;
import java.util.Map;

/**
 * HR 投递大屏统计查询。
 */
@Mapper
public interface JobStatsMapper {

    /** 在招岗位数（当前 HR 发布、招聘中）。 */
    @Select("""
            SELECT COUNT(*) FROM job_post
            WHERE deleted = 0 AND status = 1 AND publisher_id = #{userId}
            """)
    long countMyJobs(@Param("userId") Long userId);

    /** 累计投递数（当前 HR 岗位收到的投递）。 */
    @Select("""
            SELECT COUNT(*) FROM job_application a
            JOIN job_post p ON a.job_id = p.id
            WHERE a.deleted = 0 AND p.deleted = 0 AND p.publisher_id = #{userId}
            """)
    long countMyApplications(@Param("userId") Long userId);

    /** 按状态分组统计。 */
    @Select("""
            SELECT a.status AS code, COUNT(*) AS value
            FROM job_application a
            JOIN job_post p ON a.job_id = p.id
            WHERE a.deleted = 0 AND p.deleted = 0 AND p.publisher_id = #{userId}
            GROUP BY a.status
            """)
    List<Map<String, Object>> countByStatus(@Param("userId") Long userId);

    /** 各岗位投递量排行。 */
    @Select("""
            SELECT p.title AS name, COUNT(a.id) AS value
            FROM job_post p
            LEFT JOIN job_application a ON a.job_id = p.id AND a.deleted = 0
            WHERE p.deleted = 0 AND p.status = 1 AND p.publisher_id = #{userId}
            GROUP BY p.id, p.title
            ORDER BY value DESC
            """)
    List<Map<String, Object>> rankByJob(@Param("userId") Long userId);

    /** 近 7 天投递趋势。 */
    @Select("""
            SELECT DATE_FORMAT(a.apply_time, '%m-%d') AS day, COUNT(*) AS value
            FROM job_application a
            JOIN job_post p ON a.job_id = p.id
            WHERE a.deleted = 0 AND p.deleted = 0 AND p.publisher_id = #{userId}
              AND a.apply_time >= DATE_SUB(CURDATE(), INTERVAL 6 DAY)
            GROUP BY day
            ORDER BY day
            """)
    List<Map<String, Object>> trend7Days(@Param("userId") Long userId);

    /** 最新投递列表（联表取岗位名、公司名、学生姓名），最多 20 条。 */
    @Select("""
            SELECT a.id AS applicationId, a.job_id AS jobId,
                   u.real_name AS studentName,
                   p.title AS jobTitle, p.company_name AS companyName,
                   a.status AS status, a.apply_time AS applyTime
            FROM job_application a
            JOIN job_post p ON a.job_id = p.id
            LEFT JOIN sys_user u ON a.student_id = u.id
            WHERE a.deleted = 0 AND p.deleted = 0 AND p.publisher_id = #{userId}
            ORDER BY a.id DESC
            LIMIT 20
            """)
    List<LatestApplyVO> latestApplies(@Param("userId") Long userId);
}
