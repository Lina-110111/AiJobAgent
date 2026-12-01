package com.campus.jobagent.modules.search.config;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import com.campus.jobagent.modules.search.SearchIndexes;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.io.StringReader;

/**
 * Elasticsearch 索引初始化：应用启动时检查索引，不存在则按预定义 mapping 创建。
 *
 * <p>索引使用自定义 ngram 分析器（1~3 字滑窗），中文可以按子串召回并高亮；
 * 关闭副本、单分片，适配本机单节点。ES 不可用时只告警，不影响主业务启动。
 */
@Slf4j
@Component
@Order(1)
@RequiredArgsConstructor
public class EsIndexInitializer implements ApplicationRunner {

    private static final String COMMON_ANALYSIS = """
            "analysis": {
              "tokenizer": {
                "ngram_tokenizer": {
                  "type": "ngram",
                  "min_gram": 1,
                  "max_gram": 3,
                  "token_chars": ["letter", "digit"]
                }
              },
              "analyzer": {
                "ngram_analyzer": {
                  "type": "custom",
                  "tokenizer": "ngram_tokenizer",
                  "filter": ["lowercase"]
                }
              }
            }
            """;

    private static final String JOB_MAPPING = """
            {
              "settings": {
                "number_of_shards": 1,
                "number_of_replicas": 0,
                "max_ngram_diff": 2,
                %s
              },
              "mappings": {
                "properties": {
                  "id":          {"type": "long"},
                  "title":       {"type": "text", "analyzer": "ngram_analyzer", "search_analyzer": "ngram_analyzer"},
                  "companyName": {"type": "text", "analyzer": "ngram_analyzer", "search_analyzer": "ngram_analyzer"},
                  "category":    {"type": "keyword"},
                  "city":        {"type": "keyword"},
                  "description": {"type": "text", "analyzer": "ngram_analyzer", "search_analyzer": "ngram_analyzer"},
                  "requirement": {"type": "text", "analyzer": "ngram_analyzer", "search_analyzer": "ngram_analyzer"},
                  "salaryMin":   {"type": "integer"},
                  "salaryMax":   {"type": "integer"},
                  "educationReq": {"type": "keyword"},
                  "deadline":    {"type": "date", "format": "date_optional_time||strict_date_optional_time"},
                  "status":      {"type": "integer"},
                  "updateTime":  {"type": "date", "format": "date_optional_time||strict_date_optional_time"}
                }
              }
            }
            """.formatted(COMMON_ANALYSIS);

    private static final String INTERN_LOG_MAPPING = """
            {
              "settings": {
                "number_of_shards": 1,
                "number_of_replicas": 0,
                "max_ngram_diff": 2,
                %s
              },
              "mappings": {
                "properties": {
                  "id":             {"type": "long"},
                  "applyId":        {"type": "long"},
                  "studentId":      {"type": "long"},
                  "weekNo":         {"type": "integer"},
                  "logDate":        {"type": "date", "format": "date_optional_time||strict_date_optional_time"},
                  "content":        {"type": "text", "analyzer": "ngram_analyzer", "search_analyzer": "ngram_analyzer"},
                  "teacherComment": {"type": "text", "analyzer": "ngram_analyzer", "search_analyzer": "ngram_analyzer"},
                  "updateTime":     {"type": "date", "format": "date_optional_time||strict_date_optional_time"}
                }
              }
            }
            """.formatted(COMMON_ANALYSIS);

    private final ElasticsearchClient client;

    @Override
    public void run(ApplicationArguments args) {
        createIfAbsent(SearchIndexes.JOB, JOB_MAPPING);
        createIfAbsent(SearchIndexes.INTERN_LOG, INTERN_LOG_MAPPING);
    }

    private void createIfAbsent(String index, String mappingJson) {
        try {
            boolean exists = client.indices().exists(e -> e.index(index)).value();
            if (exists) {
                return;
            }
            client.indices().create(c -> c.index(index).withJson(new StringReader(mappingJson)));
            log.info("Elasticsearch 索引已创建：{}", index);
        } catch (Exception e) {
            log.warn("Elasticsearch 索引初始化失败（全文搜索暂不可用）：index={}, reason={}", index, e.getMessage());
        }
    }
}
