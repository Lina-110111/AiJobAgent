package com.campus.jobagent.modules.behavior.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 用户行为埋点实体，对应数据库表 {@code user_behavior}。
 *
 * <p>采集链路：前端上报 → Controller → Service（校验）→ 落库 MySQL + 发送 Kafka。
 * 表结构定义在 {@code deploy/sql/schema.sql}（实时推荐第 1 步），本实体与之一一对应，
 * 因此不包含 create_time / update_time / deleted 等公共字段。
 */
@Data
@TableName("user_behavior")
public class UserBehavior implements Serializable {

    @TableId(type = IdType.AUTO)
    private Long id;

    /** 用户ID：登录态下以后端解析为准；未登录时取前端上报值 */
    private Long userId;

    /** 行为类型：VIEW / SEARCH / APPLY / CLICK / STAY */
    private String eventType;

    /** 目标类型：JOB / POLICY / RESUME 等（表示行为作用于哪类页面/对象） */
    private String targetType;

    /** 目标ID（如岗位ID、政策ID） */
    private Long targetId;

    /** 类别快照（如岗位类别），便于后续聚合统计 */
    private String category;

    /** 搜索关键词（SEARCH 行为使用） */
    private String keywords;

    /** 停留秒数（STAY 行为使用） */
    private Integer staySeconds;

    /** 扩展信息（JSON 字符串）：存放页面路径 page 等额外字段，避免频繁改表 */
    private String extra;

    /** 客户端 IP */
    private String clientIp;

    /** 行为发生时间：前端不传则取服务器当前时间 */
    private LocalDateTime eventTime;
}
