package com.campus.jobagent.modules.search.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;

/**
 * 岗位搜索命中项：原始字段 + 高亮片段（已转义，仅含 em 标签）。
 */
@Schema(description = "岗位搜索命中项")
public record JobSearchHitVO(
        Long id,
        String title,
        String companyName,
        String city,
        String category,
        Integer salaryMin,
        Integer salaryMax,
        String educationReq,
        LocalDate deadline,
        Highlight highlight) {

    @Schema(description = "高亮字段：匹配词用 em 标签包裹，其余内容已做 HTML 转义")
    public record Highlight(String title, String companyName, String description) {
    }
}
