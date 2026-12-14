package com.fenglin.springboottest.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 个人中心·收藏，对应表 app_favorite */
@Data
@TableName("app_favorite")
public class Favorite {
	@TableId(type = IdType.AUTO)
	private Long id;
	private String account;
	private Long itemId;
	private LocalDateTime createdAt;
}
