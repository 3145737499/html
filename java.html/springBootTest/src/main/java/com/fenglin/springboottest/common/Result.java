package com.fenglin.springboottest.common;

import lombok.Data;

/**
 * 统一接口返回结构
 * 前端 auth.js 依赖 success / message / token 三个字段
 */
@Data
public class Result {

	private boolean success;
	private String message;
	private String token;
	/** 刷新令牌（登录/注册时随 access token 一起下发） */
	private String refreshToken;
	private Object data;

	public static Result ok(String message) {
		Result r = new Result();
		r.success = true;
		r.message = message;
		return r;
	}

	public static Result ok(String token, String message) {
		Result r = new Result();
		r.success = true;
		r.token = token;
		r.message = message;
		return r;
	}

	public static Result fail(String message) {
		Result r = new Result();
		r.success = false;
		r.message = message;
		return r;
	}

	/** 双令牌登录成功：access + refresh + 附加数据 */
	public static Result ok(String token, String refreshToken, String message, Object data) {
		Result r = new Result();
		r.success = true;
		r.token = token;
		r.refreshToken = refreshToken;
		r.message = message;
		r.data = data;
		return r;
	}
}
