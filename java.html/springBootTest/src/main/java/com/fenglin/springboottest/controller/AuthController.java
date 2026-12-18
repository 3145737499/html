package com.fenglin.springboottest.controller;

import com.fenglin.springboottest.common.Result;
import com.fenglin.springboottest.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.HashMap;
import java.util.Map;

/**
 * 认证接口
 * 约定（与前端 src/api/auth.js 一致）：
 *   GET  /api/auth/captcha   -> { success, message, data: { key, image } }
 *   POST /api/auth/register  body: { account, password, code, captchaKey } -> { success, token, refreshToken, message }
 *   POST /api/auth/login     body: { account, password }   -> { success, token, refreshToken, message, data:account }
 *   POST /api/auth/logout    body: { token, refreshToken } -> { success, message }
 *   POST /api/auth/refresh   body: { refreshToken }        -> { success, token, refreshToken, data:account }
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

	@Autowired
	private AuthService authService;

	@GetMapping("/captcha")
	public Result captcha(HttpServletRequest request) {
		return authService.getCaptcha(clientIp(request));
	}

	@PostMapping("/register")
	public Result register(@RequestBody Map<String, String> body) {
		return authService.register(
				body.get("account"),
				body.get("password"),
				body.get("code"),
				body.get("captchaKey"));
	}

	@PostMapping("/login")
	public Result login(@RequestBody Map<String, String> body) {
		return authService.login(body.get("account"), body.get("password"));
	}

	@PostMapping("/logout")
	public Result logout(@RequestBody Map<String, String> body) {
		return authService.logout(body.get("token"), body.get("refreshToken"));
	}

	/** 用 refresh token 换新 access token（前端检测到过期时自动调用） */
	@PostMapping("/refresh")
	public Result refresh(@RequestBody Map<String, String> body) {
		return authService.refresh(body.get("refreshToken"));
	}

	/** 演示级第三方登录：body { provider: qq|wechat|email } */
	@PostMapping("/social")
	public Result social(@RequestBody Map<String, String> body) {
		return authService.socialLogin(body == null ? null : body.get("provider"));
	}

	/** 发送邮箱注册验证码：body { email } -> data: { demo, demoCode? } */
	@PostMapping("/email-code")
	public Result emailCode(@RequestBody Map<String, String> body) {
		return authService.sendEmailCode(body == null ? null : body.get("email"));
	}

	/** 邮箱验证码注册：body { account, password, email, emailCode } */
	@PostMapping("/register-by-email")
	public Result registerByEmail(@RequestBody Map<String, String> body) {
		if (body == null) return Result.fail("参数缺失");
		return authService.registerByEmail(
				body.get("account"), body.get("password"), body.get("email"), body.get("emailCode"));
	}

	/**
	 * 当前登录用户自身信息（供前端判断是否展示「后台管理」入口）
	 * 需携带 Authorization: Bearer <token>，无效返回 401
	 */
	@GetMapping("/me")
	public Result me(@RequestHeader(value = "Authorization", required = false) String authorization) {
		if (authorization == null || !authorization.startsWith("Bearer ")) {
			return Result.fail("未登录或登录已失效，请重新登录");
		}
		String token = authorization.substring(7).trim();
		if (!authService.isTokenValid(token)) {
			return Result.fail("未登录或登录已失效，请重新登录");
		}
		Map<String, String> data = new HashMap<>();
		data.put("account", authService.getAccount(token));
		data.put("role", authService.getRole(token));
		Result r = Result.ok("ok");
		r.setData(data);
		return r;
	}

	/** 取客户端 IP（兼容 Vite 代理 / 内网穿透 / Cloudflared） */
	private String clientIp(HttpServletRequest request) {
		String xff = request.getHeader("X-Forwarded-For");
		if (xff != null && !xff.isBlank()) {
			return xff.split(",")[0].trim();
		}
		String ip = request.getRemoteAddr();
		return ip == null ? "unknown" : ip;
	}
}
