package com.campus.jobagent.modules.search.service;

import com.campus.jobagent.modules.search.doc.InternLogDoc;
import com.campus.jobagent.modules.search.doc.JobDoc;
import com.campus.jobagent.modules.search.dto.InternLogSearchHitVO;
import com.campus.jobagent.modules.search.dto.JobSearchHitVO;
import com.campus.jobagent.modules.search.dto.SearchPageVO;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.util.List;

/**
 * 全文检索服务：岗位 / 实习日志。
 *
 * <p>检索命中后由服务端做高亮：先把原文 HTML 转义，再把关键词替换为 {@code <em>} 标签，
 * 避免把数据库内容原样塞进 v-html 造成 XSS。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SearchService {

    private static final int SUGGEST_SIZE = 8;
    private static final int SNIPPET_RADIUS = 40;

    private final ElasticsearchOperations operations;

    /** 岗位检索（仅招聘中）。 */
    public SearchPageVO searchJobs(String keyword, int page, int size) {
        String kw = normalize(keyword);
        if (kw.isEmpty()) {
            return new SearchPageVO(0, page, size, List.of());
        }
        try {
            NativeQuery query = NativeQuery.builder()
                    .withQuery(q -> q.bool(b -> b
                            .must(m -> m.multiMatch(mm -> mm
                                    .fields("title^3", "companyName^2", "category^1.5",
                                            "city", "description", "requirement")
                                    .query(kw)))
                            .filter(f -> f.term(t -> t.field("status").value(1)))))
                    .withPageable(PageRequest.of(page - 1, size))
                    .build();
            SearchHits<JobDoc> hits = operations.search(query, JobDoc.class);
            List<JobSearchHitVO> records = hits.getSearchHits().stream()
                    .map(SearchHit::getContent)
                    .map(doc -> toJobHit(doc, kw))
                    .toList();
            return new SearchPageVO(hits.getTotalHits(), page, size, records);
        } catch (Exception e) {
            log.warn("岗位全文检索失败，返回空结果：{}", e.getMessage());
            return new SearchPageVO(0, page, size, List.of());
        }
    }

    /** 实习日志检索。 */
    public SearchPageVO searchInternLogs(String keyword, int page, int size) {
        String kw = normalize(keyword);
        if (kw.isEmpty()) {
            return new SearchPageVO(0, page, size, List.of());
        }
        try {
            NativeQuery query = NativeQuery.builder()
                    .withQuery(q -> q.multiMatch(mm -> mm
                            .fields("content^2", "teacherComment")
                            .query(kw)))
                    .withPageable(PageRequest.of(page - 1, size))
                    .build();
            SearchHits<InternLogDoc> hits = operations.search(query, InternLogDoc.class);
            List<InternLogSearchHitVO> records = hits.getSearchHits().stream()
                    .map(SearchHit::getContent)
                    .map(doc -> toInternHit(doc, kw))
                    .toList();
            return new SearchPageVO(hits.getTotalHits(), page, size, records);
        } catch (Exception e) {
            log.warn("实习日志全文检索失败，返回空结果：{}", e.getMessage());
            return new SearchPageVO(0, page, size, List.of());
        }
    }

    /** 岗位搜索联想：返回命中最多的岗位标题。 */
    public List<String> suggestJobs(String keyword) {
        String kw = normalize(keyword);
        if (kw.isEmpty()) {
            return List.of();
        }
        try {
            NativeQuery query = NativeQuery.builder()
                    .withQuery(q -> q.multiMatch(mm -> mm
                            .fields("title^3", "companyName^2", "requirement", "description")
                            .query(kw)))
                    .withPageable(PageRequest.of(0, SUGGEST_SIZE))
                    .build();
            return operations.search(query, JobDoc.class).getSearchHits().stream()
                    .map(SearchHit::getContent)
                    .map(JobDoc::getTitle)
                    .filter(title -> title != null && !title.isBlank())
                    // 只保留标题本身包含关键词的联想，避免靠企业名/技能命中却标题不含词的岗位混入
                    .filter(title -> title.toLowerCase().contains(kw.toLowerCase()))
                    .distinct()
                    .limit(SUGGEST_SIZE)
                    .toList();
        } catch (Exception e) {
            log.warn("岗位搜索联想失败：{}", e.getMessage());
            return List.of();
        }
    }

    /** 实习日志搜索联想：返回命中的日志片段（截断）。 */
    public List<String> suggestInternLogs(String keyword) {
        String kw = normalize(keyword);
        if (kw.isEmpty()) {
            return List.of();
        }
        try {
            NativeQuery query = NativeQuery.builder()
                    .withQuery(q -> q.multiMatch(mm -> mm
                            .fields("content^2", "teacherComment")
                            .query(kw)))
                    .withPageable(PageRequest.of(0, SUGGEST_SIZE))
                    .build();
            return operations.search(query, InternLogDoc.class).getSearchHits().stream()
                    .map(SearchHit::getContent)
                    .map(InternLogDoc::getContent)
                    .filter(text -> text != null && !text.isBlank())
                    // 先按原始正文判断是否包含关键词，再围绕关键词截取片段，避免关键词被截掉后片段不含词
                    .filter(text -> text.toLowerCase().contains(kw.toLowerCase()))
                    .map(text -> snippet(text, kw))
                    .distinct()
                    .limit(SUGGEST_SIZE)
                    .toList();
        } catch (Exception e) {
            log.warn("实习日志搜索联想失败：{}", e.getMessage());
            return List.of();
        }
    }

    private JobSearchHitVO toJobHit(JobDoc doc, String kw) {
        return new JobSearchHitVO(
                doc.getId(),
                doc.getTitle(),
                doc.getCompanyName(),
                doc.getCity(),
                doc.getCategory(),
                doc.getSalaryMin(),
                doc.getSalaryMax(),
                doc.getEducationReq(),
                doc.getDeadline(),
                new JobSearchHitVO.Highlight(
                        mark(doc.getTitle(), kw),
                        mark(doc.getCompanyName(), kw),
                        mark(snippet(doc.getDescription(), kw), kw)));
    }

    private InternLogSearchHitVO toInternHit(InternLogDoc doc, String kw) {
        return new InternLogSearchHitVO(
                doc.getId(),
                doc.getApplyId(),
                doc.getStudentId(),
                doc.getWeekNo(),
                doc.getLogDate(),
                new InternLogSearchHitVO.Highlight(
                        mark(snippet(doc.getContent(), kw), kw),
                        mark(snippet(doc.getTeacherComment(), kw), kw)));
    }

    private static String normalize(String keyword) {
        if (keyword == null) {
            return "";
        }
        String trimmed = keyword.trim();
        return trimmed.length() > 64 ? trimmed.substring(0, 64) : trimmed;
    }

    /** 截取关键词附近的片段，避免把整段长文本返回给前端。 */
    private static String snippet(String text, String kw) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (kw.isEmpty()) {
            return text.length() > SNIPPET_RADIUS * 2
                    ? text.substring(0, SNIPPET_RADIUS * 2) + "…"
                    : text;
        }
        int idx = text.toLowerCase().indexOf(kw.toLowerCase());
        if (idx < 0) {
            return text.length() > SNIPPET_RADIUS * 2
                    ? text.substring(0, SNIPPET_RADIUS * 2) + "…"
                    : text;
        }
        int start = Math.max(0, idx - SNIPPET_RADIUS);
        int end = Math.min(text.length(), idx + kw.length() + SNIPPET_RADIUS);
        String prefix = start > 0 ? "…" : "";
        String suffix = end < text.length() ? "…" : "";
        return prefix + text.substring(start, end) + suffix;
    }

    /** HTML 转义后，把关键词替换为 em 高亮标签。 */
    private static String mark(String text, String kw) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String safe = HtmlUtils.htmlEscape(text);
        if (kw.isEmpty()) {
            return safe;
        }
        String lower = safe.toLowerCase();
        String kwLower = kw.toLowerCase();
        StringBuilder sb = new StringBuilder(safe.length() + 16);
        int from = 0;
        int idx;
        while ((idx = lower.indexOf(kwLower, from)) >= 0) {
            sb.append(safe, from, idx)
                    .append("<em class=\"hl\">")
                    .append(safe, idx, idx + kw.length())
                    .append("</em>");
            from = idx + kw.length();
        }
        sb.append(safe.substring(from));
        return sb.toString();
    }
}
