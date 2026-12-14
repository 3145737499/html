package com.fenglin.springboottest.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 个人中心·浏览足迹，对应表 app_visit */
@Data
@TableName("app_visit")
public class Visit {
	@TableId(type = IdType.AUTO)
	private Long id;
	private String account;
	private Long itemId;
	private Integer times;
	private LocalDateTime createdAt;
	private LocalDateTime updatedAt;
}
