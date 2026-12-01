package com.campus.jobagent.modules.search.dto;

import java.util.List;

/**
 * 全文搜索分页结果。
 */
public record SearchPageVO(long total, int page, int size, List<?> records) {
}
