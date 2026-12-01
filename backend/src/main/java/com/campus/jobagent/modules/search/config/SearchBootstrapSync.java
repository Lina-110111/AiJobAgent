package com.campus.jobagent.modules.search.config;

import com.campus.jobagent.modules.search.doc.JobDoc;
import com.campus.jobagent.modules.search.service.SearchSyncService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.stereotype.Component;

/**
 * 首次启动引导：索引为空时自动做一次全量同步，保证页面打开即可搜索。
 *
 * <p>依赖 {@link EsIndexInitializer} 先创建索引，因此顺序排在其后；
 * ES 不可用时只告警，不影响应用启动。
 */
@Slf4j
@Component
@Order(2)
@RequiredArgsConstructor
public class SearchBootstrapSync implements ApplicationRunner {

    private final ElasticsearchOperations operations;
    private final SearchSyncService searchSyncService;

    @Override
    public void run(ApplicationArguments args) {
        try {
            NativeQuery all = NativeQuery.builder()
                    .withQuery(q -> q.matchAll(m -> m))
                    .build();
            if (operations.count(all, JobDoc.class) > 0) {
                return;
            }
            log.info("全文索引为空，执行首次全量同步");
            String result = searchSyncService.rebuildAll();
            log.info("首次全量同步完成：{}", result);
        } catch (Exception e) {
            log.warn("首次全量同步失败（可稍后调用 /api/search/rebuild 重建）：{}", e.getMessage());
        }
    }
}
