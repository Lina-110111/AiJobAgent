package com.campus.jobagent.modules.search.repository;

import com.campus.jobagent.modules.search.doc.InternLogDoc;
import org.springframework.data.repository.NoRepositoryBean;
import org.springframework.data.elasticsearch.repository.ElasticsearchRepository;

/**
 * 实习日志检索仓储（声明式接口保留作扩展用）。
 *
 * <p>同 {@link JobSearchRepository}，统一走 {@code ElasticsearchOperations}，
 * 禁止启动期实例化，避免 ES 不可用时影响应用启动。
 */
@NoRepositoryBean
public interface InternLogSearchRepository extends ElasticsearchRepository<InternLogDoc, Long> {
}
