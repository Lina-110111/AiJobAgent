package com.campus.jobagent.modules.behavior.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.campus.jobagent.common.api.ResultCode;
import com.campus.jobagent.common.exception.BizException;
import com.campus.jobagent.common.util.JsonUtils;
import com.campus.jobagent.common.util.SecurityUtils;
import com.campus.jobagent.modules.behavior.dto.BehaviorReportRequest;
import com.campus.jobagent.modules.behavior.entity.UserBehavior;
import com.campus.jobagent.modules.behavior.mapper.UserBehaviorMapper;
import com.campus.jobagent.modules.behavior.producer.UserBehaviorProducer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 用户行为埋点服务：校验上报数据 → 落库 MySQL → 发送 Kafka。
 *
 * <p>设计要点（课程项目，保持简单）：
 * <ul>
 *   <li>userId 权威来源：已登录时取 JWT 登录态，未登录时降级取请求体上报值（支持游客埋点）。</li>
 *   <li>落库与发 MQ 解耦：先落库成功再异步发 Kafka，MQ 失败不影响主链路，仅记日志。</li>
 *   <li>页面路径 page 合并进 extra JSON 字段存储，避免为单一字段频繁改表。</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserBehaviorService extends ServiceImpl<UserBehaviorMapper, UserBehavior> {

    private final UserBehaviorProducer behaviorProducer;

    /** 允许的行为类型白名单，与 user_behavior.event_type 注释保持一致 */
    private static final Set<String> ALLOWED_EVENT_TYPES =
            Set.of("VIEW", "SEARCH", "APPLY", "CLICK", "STAY");

    /**
     * 上报一条用户行为：校验 → 落库 → 发 Kafka。
     *
     * @param req      前端上报数据
     * @param clientIp 客户端 IP（Controller 从请求中解析）
     * @return 落库后的行为记录
     */
    @Transactional(rollbackFor = Exception.class)
    public UserBehavior report(BehaviorReportRequest req, String clientIp) {
        // 1. 校验行为类型：统一转大写后匹配白名单
        String eventType = req.getEventType().trim().toUpperCase();
        if (!ALLOWED_EVENT_TYPES.contains(eventType)) {
            throw BizException.of(ResultCode.PARAM_INVALID, "不支持的行为类型：" + eventType);
        }

        // 2. 确定 userId：已登录以后端登录态为准（权威，防伪造），未登录则取前端上报值
        Long userId = resolveUserId(req.getUserId());
        if (userId == null) {
            throw BizException.of(ResultCode.PARAM_INVALID, "缺少用户ID：未登录时必须在请求体中传入 userId");
        }

        // 3. 组装落库实体
        UserBehavior behavior = new UserBehavior();
        behavior.setUserId(userId);
        behavior.setEventType(eventType);
        behavior.setTargetType(req.getTargetType());
        behavior.setTargetId(req.getTargetId());
        behavior.setCategory(req.getCategory());
        behavior.setKeywords(req.getKeywords());
        behavior.setStaySeconds(req.getStaySeconds());
        behavior.setClientIp(clientIp);
        behavior.setEventTime(req.getEventTime() != null ? req.getEventTime() : LocalDateTime.now());
        // 把 page 与 extra 合并为 JSON 存入 extra 字段（表无独立 page 列）
        behavior.setExtra(buildExtra(req.getPage(), req.getExtra()));

        // 4. 落库 MySQL
        save(behavior);
        log.debug("行为埋点已落库 id={} userId={} eventType={}", behavior.getId(), userId, eventType);

        // 5. 异步发送 Kafka（失败不影响主链路，Producer 内部已捕获异常并记录日志）
        behaviorProducer.send(behavior);

        return behavior;
    }

    /**
     * 分页查询当前登录用户的行为记录，便于演示验证落库结果。
     */
    public Page<UserBehavior> pageMyBehaviors(long pageNum, long pageSize) {
        Long userId = SecurityUtils.getUserId();
        return page(new Page<>(pageNum, pageSize), Wrappers.<UserBehavior>lambdaQuery()
                .eq(UserBehavior::getUserId, userId)
                .orderByDesc(UserBehavior::getEventTime)
                .orderByDesc(UserBehavior::getId));
    }

    /**
     * 优先取登录态 userId；未登录（上报接口在白名单内，允许匿名访问）时降级使用请求体传入的 userId。
     */
    private Long resolveUserId(Long reqUserId) {
        try {
            return SecurityUtils.getUserId();
        } catch (Exception e) {
            return reqUserId;
        }
    }

    /**
     * 把页面路径 page 与前端 extra 合并为 JSON 字符串。
     * 若前端 extra 是合法 JSON 则合并其字段；否则把原文作为 extra 字段值存放，保证不丢数据。
     */
    private String buildExtra(String page, String extra) {
        boolean pageBlank = page == null || page.isBlank();
        boolean extraBlank = extra == null || extra.isBlank();
        if (pageBlank && extraBlank) {
            return null;
        }
        Map<String, Object> map = new LinkedHashMap<>();
        if (!pageBlank) {
            map.put("page", page.trim());
        }
        if (!extraBlank) {
            Map<String, Object> parsed = JsonUtils.parseMap(extra);
            // parseMap 解析失败时只会返回 {raw=..., parseError=...}，此时把原文当普通字段存放
            if (parsed.size() == 1 && parsed.containsKey("raw")) {
                map.put("extra", extra);
            } else {
                map.putAll(parsed);
            }
        }
        return JsonUtils.toJson(map);
    }
}
