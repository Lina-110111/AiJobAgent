package com.campus.jobagent.modules.search.dto;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDate;

/**
 * 实习日志搜索命中项。
 */
@Schema(description = "实习日志搜索命中项")
public record InternLogSearchHitVO(
        Long id,
        Long applyId,
        Long studentId,
        Integer weekNo,
        LocalDate logDate,
        Highlight highlight) {

    @Schema(description = "高亮字段：匹配词用 em 标签包裹，其余内容已做 HTML 转义")
    public record Highlight(String content, String teacherComment) {
    }
}
