package com.fenglin.springboottest.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fenglin.springboottest.entity.TokenBlacklist;
import org.apache.ibatis.annotations.Mapper;

/** JWT 令牌黑名单 Mapper */
@Mapper
public interface TokenBlacklistMapper extends BaseMapper<TokenBlacklist> {
}
