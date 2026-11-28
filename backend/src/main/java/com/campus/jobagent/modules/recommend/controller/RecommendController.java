package com.campus.jobagent.modules.recommend.controller;

import com.campus.jobagent.common.api.Result;
import com.campus.jobagent.common.util.SecurityUtils;
import com.campus.jobagent.modules.recommend.dto.FeatureProfileVO;
import com.campus.jobagent.modules.recommend.service.FeatureService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 实时推荐 - 特征查询接口（实时推荐第 2 步出口）。
 *
 * <p>提供用户兴趣画像查询，供前端“猜你喜欢”/个性化推荐展示，也可作为后续在线打分的特征来源。
 */
@Tag(name = "实时推荐-特征", description = "用户兴趣特征查询")
@RestController
@RequestMapping("/api/recommend")
@RequiredArgsConstructor
public class RecommendController {

    private final FeatureService featureService;

    @Operation(summary = "查询当前登录用户的兴趣特征画像")
    @GetMapping("/features/me")
    public Result<FeatureProfileVO> myFeatures(@RequestParam(defaultValue = "10") int topN) {
        return Result.ok(featureService.getProfile(SecurityUtils.getUserId(), topN));
    }

    @Operation(summary = "查询指定用户的兴趣特征画像（管理员/演示）")
    @GetMapping("/features/{userId}")
    public Result<FeatureProfileVO> userFeatures(@PathVariable Long userId,
                                                 @RequestParam(defaultValue = "10") int topN) {
        return Result.ok(featureService.getProfile(userId, topN));
    }
}
