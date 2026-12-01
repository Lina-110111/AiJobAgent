package com.campus.jobagent.modules.search;

/**
 * 全文检索索引名常量。
 *
 * <p>注解参数要求编译期常量，因此索引名统一在这里定义，
 * 索引初始化与文档注解共用同一份，避免两处配置不一致。
 */
public final class SearchIndexes {

    public static final String JOB = "job-agent-job";

    public static final String INTERN_LOG = "job-agent-intern-log";

    private SearchIndexes() {
    }
}
