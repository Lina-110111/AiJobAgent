package com.campus.jobagent.modules.search.doc;

import com.campus.jobagent.modules.search.SearchIndexes;
import lombok.Data;
import org.springframework.data.annotation.Id;
import org.springframework.data.elasticsearch.annotations.DateFormat;
import org.springframework.data.elasticsearch.annotations.Document;
import org.springframework.data.elasticsearch.annotations.Field;
import org.springframework.data.elasticsearch.annotations.FieldType;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * 岗位全文检索文档（MySQL job_post → Elasticsearch）。
 *
 * <p>索引使用自定义 ngram 分析器（1~3 字滑窗），支持中文子串匹配与关键词高亮。
 */
@Data
@Document(indexName = SearchIndexes.JOB)
public class JobDoc {

    @Id
    private Long id;

    @Field(type = FieldType.Text, analyzer = "ngram_analyzer", searchAnalyzer = "ngram_analyzer")
    private String title;

    @Field(type = FieldType.Text, analyzer = "ngram_analyzer", searchAnalyzer = "ngram_analyzer")
    private String companyName;

    @Field(type = FieldType.Keyword)
    private String category;

    @Field(type = FieldType.Keyword)
    private String city;

    @Field(type = FieldType.Text, analyzer = "ngram_analyzer", searchAnalyzer = "ngram_analyzer")
    private String description;

    @Field(type = FieldType.Text, analyzer = "ngram_analyzer", searchAnalyzer = "ngram_analyzer")
    private String requirement;

    @Field(type = FieldType.Integer)
    private Integer salaryMin;

    @Field(type = FieldType.Integer)
    private Integer salaryMax;

    @Field(type = FieldType.Keyword)
    private String educationReq;

    @Field(type = FieldType.Date, format = DateFormat.date)
    private LocalDate deadline;

    @Field(type = FieldType.Integer)
    private Integer status;

    @Field(type = FieldType.Date, format = DateFormat.date_hour_minute_second)
    private LocalDateTime updateTime;
}
