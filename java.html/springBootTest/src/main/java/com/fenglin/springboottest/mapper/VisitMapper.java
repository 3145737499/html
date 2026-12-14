package com.fenglin.springboottest.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fenglin.springboottest.entity.Visit;
import org.apache.ibatis.annotations.Mapper;

/** 个人中心·浏览足迹 Mapper */
@Mapper
public interface VisitMapper extends BaseMapper<Visit> {
}
