package com.fenglin.springboottest.controller;

import com.fenglin.springboottest.common.Result;
import com.fenglin.springboottest.service.AuthService;
import com.fenglin.springboottest.service.ProfileService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 个人中心接口（均需登录，账号从令牌解析，不接受前端传入）
 *   GET  /api/profile                    -> 汇总（账户/积分/收藏/足迹/我的留句）
 *   GET  /api/profile/favorite?itemId=   -> 是否已收藏
 *   POST /api/profile/favorite {itemId}  -> 收藏/取消（toggle）
 *   POST /api/profile/visit {itemId}     -> 记录浏览足迹
 */
@RestController
@RequestMapping("/api/profile")
public class ProfileController {

	@Autowired private ProfileService profileService;
	@Autowired private AuthService authService;

	@GetMapping
	public Result summary(@RequestHeader(value = "Authorization", required = false) String authorization) {
		String account = requireAccount(authorization);
		if (account == null) return Result.fail("未登录或登录已失效，请重新登录");
		return profileService.summary(account);
	}

	/** 成就徽章墙：GET /api/profile/achievements */
	@GetMapping("/achievements")
	public Result achievements(@RequestHeader(value = "Authorization", required = false) String authorization) {
		String account = requireAccount(authorization);
		if (account == null) return Result.fail("未登录或登录已失效，请重新登录");
		return profileService.achievements(account);
	}

	@GetMapping("/favorite")
	public Result isFavorite(@RequestHeader(value = "Authorization", required = false) String authorization,
							 @RequestParam Long itemId) {
		String account = requireAccount(authorization);
		if (account == null) return Result.fail("未登录或登录已失效，请重新登录");
		return profileService.isFavorite(account, itemId);
	}

	@PostMapping("/favorite")
	public Result toggle(@RequestHeader(value = "Authorization", required = false) String authorization,
						 @RequestBody Map<String, Object> body) {
		String account = requireAccount(authorization);
		if (account == null) return Result.fail("未登录或登录已失效，请重新登录");
		Long itemId = toLong(body == null ? null : body.get("itemId"));
		return profileService.toggleFavorite(account, itemId);
	}

	@PostMapping("/visit")
	public Result visit(@RequestHeader(value = "Authorization", required = false) String authorization,
						@RequestBody Map<String, Object> body) {
		String account = requireAccount(authorization);
		if (account == null) return Result.fail("未登录或登录已失效，请重新登录");
		Long itemId = toLong(body == null ? null : body.get("itemId"));
		return profileService.recordVisit(account, itemId);
	}

	/** 上报听雨成绩（只在登录后记录，取历史最高分）POST /api/profile/rain {score} */
	@PostMapping("/rain")
	public Result rain(@RequestHeader(value = "Authorization", required = false) String authorization,
					   @RequestBody Map<String, Object> body) {
		String account = requireAccount(authorization);
		if (account == null) return Result.fail("未登录或登录已失效，请重新登录");
		Integer score = toInt(body == null ? null : body.get("score"));
		return profileService.reportRain(account, score);
	}

	/** 修改昵称 POST /api/profile/nickname {nickname} */
	@PostMapping("/nickname")
	public Result nickname(@RequestHeader(value = "Authorization", required = false) String authorization,
						   @RequestBody Map<String, Object> body) {
		String account = requireAccount(authorization);
		if (account == null) return Result.fail("未登录或登录已失效，请重新登录");
		Object nv = body == null ? null : body.get("nickname");
		return profileService.updateNickname(account, nv == null ? null : String.valueOf(nv));
	}

	/** 从 Bearer token 解析账号（令牌无效返回 null） */
	private String requireAccount(String authorization) {
		if (authorization == null || !authorization.startsWith("Bearer ")) return null;
		String token = authorization.substring(7).trim();
		if (!authService.isTokenValid(token)) return null;
		return authService.getAccount(token);
	}

	private Long toLong(Object v) {
		if (v == null) return null;
		try {
			return v instanceof Number ? ((Number) v).longValue() : Long.valueOf(String.valueOf(v).trim());
		} catch (Exception e) {
			return null;
		}
	}

	private Integer toInt(Object v) {
		if (v == null) return null;
		try {
			return v instanceof Number ? ((Number) v).intValue() : Integer.valueOf(String.valueOf(v).trim());
		} catch (Exception e) {
			return null;
		}
	}
}
