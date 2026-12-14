package com.fenglin.springboottest.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.fenglin.springboottest.entity.Favorite;
import org.apache.ibatis.annotations.Mapper;

/** 个人中心·收藏 Mapper */
@Mapper
public interface FavoriteMapper extends BaseMapper<Favorite> {
}
