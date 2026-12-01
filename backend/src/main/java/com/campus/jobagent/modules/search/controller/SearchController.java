package com.campus.jobagent.modules.search.controller;

import com.campus.jobagent.common.api.Result;
import com.campus.jobagent.modules.search.dto.SearchPageVO;
import com.campus.jobagent.modules.search.service.SearchService;
import com.campus.jobagent.modules.search.service.SearchSyncService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 全文检索接口：岗位 / 实习日志 / 搜索联想 / 索引重建。
 */
@Tag(name = "全文搜索", description = "Elasticsearch 全文检索与联想")
@RestController
@RequestMapping("/api/search")
@RequiredArgsConstructor
public class SearchController {

    private final SearchService searchService;
    private final SearchSyncService searchSyncService;

    @Operation(summary = "岗位全文检索（含高亮）")
    @GetMapping("/jobs")
    public Result<SearchPageVO> searchJobs(@RequestParam(required = false) String keyword,
                                           @RequestParam(defaultValue = "1") int page,
                                           @RequestParam(defaultValue = "10") int size) {
        return Result.ok(searchService.searchJobs(keyword, clampPage(page), clampSize(size)));
    }

    @Operation(summary = "实习日志全文检索（含高亮）")
    @GetMapping("/intern-logs")
    public Result<SearchPageVO> searchInternLogs(@RequestParam(required = false) String keyword,
                                                 @RequestParam(defaultValue = "1") int page,
                                                 @RequestParam(defaultValue = "10") int size) {
        return Result.ok(searchService.searchInternLogs(keyword, clampPage(page), clampSize(size)));
    }

    @Operation(summary = "搜索联想：type=job|intern")
    @GetMapping("/suggest")
    public Result<List<String>> suggest(@RequestParam(defaultValue = "job") String type,
                                        @RequestParam(required = false) String keyword) {
        List<String> suggestions = "intern".equalsIgnoreCase(type)
                ? searchService.suggestInternLogs(keyword)
                : searchService.suggestJobs(keyword);
        return Result.ok(suggestions);
    }

    @Operation(summary = "全量重建全文索引（管理员）")
    @PostMapping("/rebuild")
    @PreAuthorize("hasAuthority('user:manage')")
    public Result<String> rebuild() {
        return Result.ok(searchSyncService.rebuildAll());
    }

    private static int clampPage(int page) {
        return Math.max(page, 1);
    }

    private static int clampSize(int size) {
        return Math.min(Math.max(size, 1), 50);
    }
}
