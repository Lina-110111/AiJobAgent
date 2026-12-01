package com.campus.jobagent.modules.search.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.campus.jobagent.modules.internship.entity.InternshipLog;
import com.campus.jobagent.modules.internship.mapper.InternshipLogMapper;
import com.campus.jobagent.modules.job.entity.JobPost;
import com.campus.jobagent.modules.job.mapper.JobPostMapper;
import com.campus.jobagent.modules.search.doc.InternLogDoc;
import com.campus.jobagent.modules.search.doc.JobDoc;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.query.DeleteQuery;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;

/**
 * MySQL → Elasticsearch 数据同步。
 *
 * <p>增量：按 {@code update_time} 游标拉取上次同步之后变化的记录写入索引；
 * 游标保存在 Redis，重启后不丢。全量：{@link #rebuildAll()} 清空索引后分批重灌。
 *
 * <p>直接使用 {@link ElasticsearchOperations}，不依赖 Repository：
 * ES 不可用时后端仍可正常启动，搜索接口降级返回空结果。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SearchSyncService {

    private static final String JOB_SYNC_KEY = "job-agent:search:sync:job";
    private static final String INTERN_SYNC_KEY = "job-agent:search:sync:intern";
    private static final DateTimeFormatter TIME_FORMAT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private final JobPostMapper jobPostMapper;
    private final InternshipLogMapper internshipLogMapper;
    private final ElasticsearchOperations operations;
    private final StringRedisTemplate redisTemplate;

    @Value("${app.search.sync-batch-size:500}")
    private int batchSize;

    /** 增量同步：岗位 + 实习日志。 */
    public String syncIncremental() {
        int jobs = syncJobs();
        int internLogs = syncInternLogs();
        return "岗位变更 " + jobs + " 条，实习日志变更 " + internLogs + " 条";
    }

    /** 全量重建：清空索引与游标后分批重灌。 */
    public String rebuildAll() {
        clear(JobDoc.class);
        clear(InternLogDoc.class);
        redisTemplate.delete(JOB_SYNC_KEY);
        redisTemplate.delete(INTERN_SYNC_KEY);

        int jobs = 0;
        int internLogs = 0;
        int n;
        do {
            n = syncJobs();
            jobs += n;
        } while (n >= batchSize);
        do {
            n = syncInternLogs();
            internLogs += n;
        } while (n >= batchSize);
        log.info("全文索引全量重建完成：岗位 {} 条，实习日志 {} 条", jobs, internLogs);
        return "岗位 " + jobs + " 条，实习日志 " + internLogs + " 条";
    }

    private int syncJobs() {
        LocalDateTime since = readSince(JOB_SYNC_KEY);
        List<JobPost> rows = jobPostMapper.selectList(new LambdaQueryWrapper<JobPost>()
                .eq(JobPost::getStatus, 1)
                .gt(since != null, JobPost::getUpdateTime, since)
                .orderByAsc(JobPost::getUpdateTime)
                .orderByAsc(JobPost::getId)
                .last("LIMIT " + Math.max(batchSize, 1)));
        if (rows.isEmpty()) {
            return 0;
        }
        operations.save(rows.stream().map(this::toJobDoc).toList());
        writeSince(JOB_SYNC_KEY, rows.stream()
                .map(JobPost::getUpdateTime)
                .filter(Objects::nonNull)
                .max(LocalDateTime::compareTo)
                .orElseGet(LocalDateTime::now));
        return rows.size();
    }

    private int syncInternLogs() {
        LocalDateTime since = readSince(INTERN_SYNC_KEY);
        List<InternshipLog> rows = internshipLogMapper.selectList(new LambdaQueryWrapper<InternshipLog>()
                .gt(since != null, InternshipLog::getUpdateTime, since)
                .orderByAsc(InternshipLog::getUpdateTime)
                .orderByAsc(InternshipLog::getId)
                .last("LIMIT " + Math.max(batchSize, 1)));
        if (rows.isEmpty()) {
            return 0;
        }
        operations.save(rows.stream().map(this::toInternDoc).toList());
        writeSince(INTERN_SYNC_KEY, rows.stream()
                .map(InternshipLog::getUpdateTime)
                .filter(Objects::nonNull)
                .max(LocalDateTime::compareTo)
                .orElseGet(LocalDateTime::now));
        return rows.size();
    }

    private void clear(Class<?> documentClass) {
        try {
            DeleteQuery all = DeleteQuery.builder(NativeQuery.builder()
                    .withQuery(q -> q.matchAll(m -> m))
                    .build()).build();
            operations.delete(all, documentClass);
        } catch (Exception e) {
            log.warn("清空索引失败（{}）：{}", documentClass.getSimpleName(), e.getMessage());
        }
    }

    private JobDoc toJobDoc(JobPost job) {
        JobDoc doc = new JobDoc();
        doc.setId(job.getId());
        doc.setTitle(job.getTitle());
        doc.setCompanyName(job.getCompanyName());
        doc.setCategory(job.getJobCategory());
        doc.setCity(job.getCity());
        doc.setDescription(job.getDescription());
        doc.setRequirement(job.getRequirement());
        doc.setSalaryMin(job.getSalaryMin());
        doc.setSalaryMax(job.getSalaryMax());
        doc.setEducationReq(job.getEducationReq());
        doc.setDeadline(job.getDeadline());
        doc.setStatus(job.getStatus());
        doc.setUpdateTime(job.getUpdateTime());
        return doc;
    }

    private InternLogDoc toInternDoc(InternshipLog log) {
        InternLogDoc doc = new InternLogDoc();
        doc.setId(log.getId());
        doc.setApplyId(log.getApplyId());
        doc.setStudentId(log.getStudentId());
        doc.setWeekNo(log.getWeekNo());
        doc.setLogDate(log.getLogDate());
        doc.setContent(log.getContent());
        doc.setTeacherComment(log.getTeacherComment());
        doc.setUpdateTime(log.getUpdateTime());
        return doc;
    }

    private LocalDateTime readSince(String key) {
        try {
            String value = redisTemplate.opsForValue().get(key);
            return value == null || value.isBlank() ? null : LocalDateTime.parse(value, TIME_FORMAT);
        } catch (Exception e) {
            log.warn("读取同步游标失败 key={}：{}", key, e.getMessage());
            return null;
        }
    }

    private void writeSince(String key, LocalDateTime time) {
        try {
            redisTemplate.opsForValue().set(key, time.format(TIME_FORMAT));
        } catch (Exception e) {
            log.warn("写入同步游标失败 key={}：{}", key, e.getMessage());
        }
    }
}
