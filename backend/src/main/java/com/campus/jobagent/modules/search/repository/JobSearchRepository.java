package com.campus.jobagent.modules.search.repository;

import com.campus.jobagent.modules.search.doc.JobDoc;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.elasticsearch.repository.ElasticsearchRepository;

/**
 * 岗位检索仓储（声明式接口保留作扩展用）。
 *
 * <p>当前同步与检索统一走 {@code ElasticsearchOperations}：这样 ES 不可用时后端仍可启动，
 * 因此这里用 {@link NoRepositoryBean} 禁止 Spring Data 在启动期实例化该接口。
 */
@NoRepositoryBean
public interface JobSearchRepository extends ElasticsearchRepository<JobDoc, Long> {
}
