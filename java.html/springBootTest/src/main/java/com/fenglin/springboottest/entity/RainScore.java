package com.fenglin.springboottest.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 个人中心·听雨最高分（每账号一行，取历史最好成绩），对应表 app_rain_score */
@Data
@TableName("app_rain_score")
public class RainScore {
	@TableId(type = IdType.AUTO)
	private Long id;
	private String account;
	/** 历史最高分（悠然/疾雨取较大者） */
	private Integer best;
	private LocalDateTime createdAt;
	private LocalDateTime updatedAt;
}
