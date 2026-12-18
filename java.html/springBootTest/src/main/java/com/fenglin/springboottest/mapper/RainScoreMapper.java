package com.fenglin.springboottest.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fenglin.springboottest.entity.RainScore;
import org.apache.ibatis.annotations.Mapper;

/** 个人中心·听雨最高分 Mapper */
@Mapper
public interface RainScoreMapper extends BaseMapper<RainScore> {
}
