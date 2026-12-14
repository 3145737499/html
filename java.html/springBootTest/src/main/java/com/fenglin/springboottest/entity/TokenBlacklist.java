package com.fenglin.springboottest.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * JWT 令牌黑名单：登出 / refresh 轮换后作废的 jti。
 * 持久化到数据库，使「登出即失效」跨后端重启依然成立（内存版重启会清空）。
 * exp 为令牌原本的过期时间戳（毫秒），到期后记录可被清理。
 */
@Data
@TableName("app_token_blacklist")
public class TokenBlacklist {
	@TableId(type = IdType.AUTO)
	private Long id;
	/** JWT 的 jti（唯一，令牌唯一标识） */
	private String jti;
	/** 令牌过期时间戳（毫秒） */
	private Long exp;
	/** 令牌类型：access / refresh（便于审计） */
	private String type;
	private LocalDateTime createdAt;
}
