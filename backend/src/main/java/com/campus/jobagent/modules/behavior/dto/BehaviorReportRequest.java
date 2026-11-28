package com.campus.jobagent.modules.behavior.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户行为上报请求体：前端埋点 SDK 采集后 POST 过来。
 *
 * <p>字段与 {@code user_behavior} 表基本对应；额外的 {@code page}（页面路径）
 * 在 Service 层合并进 {@code extra} JSON 字段存储，避免为单一字段改表。
 */
@Data
@Schema(description = "用户行为上报请求")
public class BehaviorReportRequest {

    @Schema(description = "用户ID（未登录时由前端传入；已登录则以后端登录态为准）", example = "1001")
    private Long userId;

    @Schema(description = "行为类型：VIEW/SEARCH/APPLY/CLICK/STAY",
            example = "VIEW", requiredMode = Schema.RequiredMode.REQUIRED)
    @NotBlank(message = "行为类型不能为空")
    @Size(max = 32, message = "行为类型长度不能超过32")
    private String eventType;

    @Schema(description = "页面路径或标识，如 /jobs、/policy/123", example = "/jobs")
    @Size(max = 255, message = "页面路径长度不能超过255")
    private String page;

    @Schema(description = "目标类型：JOB/POLICY/RESUME 等", example = "JOB")
    @Size(max = 32)
    private String targetType;

    @Schema(description = "目标ID，如岗位ID、政策ID", example = "2001")
    private Long targetId;

    @Schema(description = "类别快照，如岗位类别", example = "后端开发")
    @Size(max = 64)
    private String category;

    @Schema(description = "搜索关键词（SEARCH 行为）", example = "Java实习")
    @Size(max = 255)
    private String keywords;

    @Schema(description = "停留秒数（STAY 行为）", example = "15")
    private Integer staySeconds;

    @Schema(description = "其他扩展信息（JSON 字符串）", example = "{\"source\":\"home\"}")
    @Size(max = 512)
    private String extra;

    @Schema(description = "行为发生时间（不传则取服务器当前时间）")
    private LocalDateTime eventTime;
}
