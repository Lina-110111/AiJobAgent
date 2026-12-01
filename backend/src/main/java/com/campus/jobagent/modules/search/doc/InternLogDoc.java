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
 * 实习日志全文检索文档（MySQL internship_log → Elasticsearch）。
 */
@Data
@Document(indexName = SearchIndexes.INTERN_LOG)
public class InternLogDoc {

    @Id
    private Long id;

    @Field(type = FieldType.Long)
    private Long applyId;

    @Field(type = FieldType.Long)
    private Long studentId;

    @Field(type = FieldType.Integer)
    private Integer weekNo;

    @Field(type = FieldType.Date, format = DateFormat.date)
    private LocalDate logDate;

    @Field(type = FieldType.Text, analyzer = "ngram_analyzer", searchAnalyzer = "ngram_analyzer")
    private String content;

    @Field(type = FieldType.Text, analyzer = "ngram_analyzer", searchAnalyzer = "ngram_analyzer")
    private String teacherComment;

    @Field(type = FieldType.Date, format = DateFormat.date_hour_minute_second)
    private LocalDateTime updateTime;
}
