package com.campus.jobagent.modules.behavior.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.jobagent.modules.behavior.entity.UserBehavior;
import org.apache.ibatis.annotations.Mapper;

/**
 * 用户行为埋点 Mapper：继承 MyBatis-Plus 的 {@link BaseMapper}，
 * 单表 CRUD 由框架自动生成，无需写 XML。
 */
@Mapper
public interface UserBehaviorMapper extends BaseMapper<UserBehavior> {
}
