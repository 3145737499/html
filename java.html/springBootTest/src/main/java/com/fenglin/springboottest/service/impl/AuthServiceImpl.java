package com.fenglin.springboottest.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fenglin.springboottest.common.JwtUtil;
import com.fenglin.springboottest.common.Result;
import com.fenglin.springboottest.entity.AdminUser;
import com.fenglin.springboottest.entity.TokenBlacklist;
import com.fenglin.springboottest.entity.User;
import com.fenglin.springboottest.mapper.AdminUserMapper;
import com.fenglin.springboottest.mapper.TokenBlacklistMapper;
import com.fenglin.springboottest.mapper.UserMapper;
import com.fenglin.springboottest.service.AuthService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * 认证业务实现
 * - 登录令牌：JWT（access 2 小时 / refresh 7 天），签名密钥跨重启稳定 → 后端重启不再掉线。
 *   登出把令牌 jti 拉黑，刷新令牌轮换。角色仍以数据库为准（getRole 查库），手改 localStorage 无效。
 * - 图形验证码：AWT 绘制水墨风图片，内存缓存（key -> 验证码 + 过期时间），5 分钟有效，一次性使用。
 *   防刷：①按 IP 限流获取频率；②验证码需"停留"极短时间才可提交（挡瞬时脚本）；③单 key 错误次数上限。
 * - 注册：校验图形验证码 + 密码长度(6-15) + 账号唯一，密码使用 BCrypt 加密后入库
 */
@Service
public class AuthServiceImpl implements AuthService {

	private static final Logger log = LoggerFactory.getLogger(AuthServiceImpl.class);

	@Autowired
	private UserMapper userMapper;

	@Autowired
	private AdminUserMapper adminUserMapper;

	/** 邮箱验证码（未配 SMTP 时走演示模式） */
	@Autowired
	private com.fenglin.springboottest.service.EmailCodeService emailCodeService;

	private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

	/* ---------------- 令牌有效期 ---------------- */
	/** access token：2 小时 */
	private static final long ACCESS_TTL = 2 * 60 * 60 * 1000L;
	/** refresh token：7 天 */
	private static final long REFRESH_TTL = 7 * 24 * 60 * 60 * 1000L;
	/** 令牌黑名单持久化（重启后登出的令牌仍失效） */
	@Autowired
	private TokenBlacklistMapper blacklistMapper;

	/* ---------------- 图形验证码 ---------------- */
	/** 图形验证码缓存：key -> (code, 过期时间, 签发时间, 已错次数) */
	private final Map<String, CodeEntry> captchaCache = new ConcurrentHashMap<>();
	private static final long CAPTCHA_TTL = 5 * 60 * 1000L;
	private final Random random = new Random();

	/** 验证码防刷①：按 IP 限制"获取验证码"频率（固定窗口，60 秒 15 次） */
	private static final long CAPTCHA_IP_WINDOW_MS = 60_000L;
	private static final int CAPTCHA_IP_MAX = 15;
	private final Map<String, long[]> captchaIpHits = new ConcurrentHashMap<>();
	private static long captchaWindowStart = System.currentTimeMillis();

	/** 验证码防刷②：验证码签发到提交至少间隔（毫秒），挡住"取码即提交"的脚本；真人填表远超此值 */
	private static final long MIN_CAPTCHA_DWELL_MS = 300L;
	/** 验证码防刷③：单个验证码最多允许的错误次数，防暴力枚举 */
	private static final int CAPTCHA_MAX_WRONG = 5;

	/** 验证码字符集：去掉易混淆的 I / O / 0 / 1 / l */
	private static final String CAPTCHA_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
	private static final int CAPTCHA_LENGTH = 4;

	/** 账号格式：邮箱 / 手机号（仅用于决定写入 email 还是 phone 列，避免越界） */
	private static final Pattern EMAIL_RE = Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
	private static final Pattern PHONE_RE = Pattern.compile("^1[3-9]\\d{9}$");

	/** 水墨配色：墨 / 青绿 / 朱砂 / 鎏金 */
	private static final Color[] INK_COLORS = {
			new Color(30, 43, 40),
			new Color(78, 141, 134),
			new Color(179, 54, 43),
			new Color(163, 127, 61),
	};

	@Override
	public Result getCaptcha(String clientIp) {
		// 防刷①：按 IP 限流，挡住脚本高频取码
		if (!allowCaptchaRequest(clientIp)) {
			return Result.fail("验证码获取太频繁了，请稍后再试");
		}

		// 顺带清理过期条目，避免内存泄漏
		long now = System.currentTimeMillis();
		captchaCache.entrySet().removeIf(e -> e.getValue().expireAt < now);

		String key = UUID.randomUUID().toString();
		StringBuilder sb = new StringBuilder(CAPTCHA_LENGTH);
		for (int i = 0; i < CAPTCHA_LENGTH; i++) {
			sb.append(CAPTCHA_CHARS.charAt(random.nextInt(CAPTCHA_CHARS.length())));
		}
		String code = sb.toString();
		captchaCache.put(key, new CodeEntry(code, now + CAPTCHA_TTL, now));

		String image;
		try {
			image = drawCaptcha(code);
		} catch (Exception e) {
			log.error("图形验证码绘制失败", e);
			return Result.fail("验证码生成失败，请重试");
		}

		Map<String, String> data = new HashMap<>();
		data.put("key", key);
		data.put("image", image);
		Result r = Result.ok("验证码已生成");
		r.setData(data);
		return r;
	}

	@Override
	public Result register(String account, String password, String code, String captchaKey) {
		// 1. 校验图形验证码（一次性，验证后即作废）
		if (captchaKey == null || code == null || code.isBlank()) {
			return Result.fail("请输入图形验证码");
		}
		CodeEntry entry = captchaCache.get(captchaKey);
		long now = System.currentTimeMillis();
		if (entry == null || entry.expireAt < now) {
			captchaCache.remove(captchaKey);
			return Result.fail("验证码已失效，请刷新后重试");
		}
		// 防刷③：错误次数超限直接作废
		if (entry.wrongAttempts >= CAPTCHA_MAX_WRONG) {
			captchaCache.remove(captchaKey);
			return Result.fail("验证码错误次数过多，请重新获取");
		}
		// 防刷②：取码后至少间隔一点时间才允许提交（真人填表远超此值）
		if (now - entry.issuedAt < MIN_CAPTCHA_DWELL_MS) {
			captchaCache.remove(captchaKey);
			return Result.fail("操作过快，请填写完信息后再提交，并重新获取验证码");
		}
		if (!entry.code.equalsIgnoreCase(code.trim())) {
			entry.wrongAttempts++;
			return Result.fail("验证码错误，请重试");
		}
		captchaCache.remove(captchaKey); // 一次性：验证通过立即作废

		// 2. 账号 / 密码校验（统一 trim，避免「注册成功却登录不上」）
		if (account == null || (account = account.trim()).isEmpty()) {
			return Result.fail("请输入账号");
		}
		if (account.length() < 3 || account.length() > 64) {
			return Result.fail("账号长度需为 3-64 位");
		}
		if (password == null || password.length() < 6 || password.length() > 15) {
			return Result.fail("密码长度需为 6-15 位");
		}

		// 3. 预查重（快速路径，给出友好提示，避免抛异常）
		Long count = userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getAccount, account));
		if (count != null && count > 0) {
			return Result.fail("该账号已注册，请直接登录");
		}

		// 4. 入库（并发安全：唯一索引兜底，撞键时回退为友好提示，绝不返回 500 崩溃）
		User user = new User();
		user.setAccount(account);
		user.setPassword(encoder.encode(password));
		user.setNickname(account);
		// 仅当账号本身符合邮箱 / 手机号格式时才写入对应列，否则留空，
		// 避免超长用户名写入 phone(VARCHAR 20) 触发字段溢出导致注册失败
		if (EMAIL_RE.matcher(account).matches()) {
			user.setEmail(account);
		} else if (PHONE_RE.matcher(account).matches()) {
			user.setPhone(account);
		}
		try {
			userMapper.insert(user);
		} catch (DuplicateKeyException dke) {
			return Result.fail("该账号已注册，请直接登录");
		}

		// 注册成功也下发双令牌（前端当前流程不用它直接登录，保留字段兼容）
		return issueTokens(account, roleOf(account), "注册成功");
	}

	@Override
	public Result login(String account, String password) {
		if (account == null || account.isBlank() || password == null || password.isBlank()) {
			return Result.fail("请输入账号和密码");
		}
		account = account.trim();
		// 前台用户：app_user
		User user = userMapper.selectOne(
				new LambdaQueryWrapper<User>().eq(User::getAccount, account));
		if (user != null) {
			if (!encoder.matches(password, user.getPassword())) {
				// 不区分「密码错误 / 账号不存在」，避免被用来枚举已注册账号
				return Result.fail("账号或密码错误");
			}
			return issueTokens(account, roleOf(account), "登录成功");
		}
		// 后台管理员：admin_user（与前台账号完全隔离）
		AdminUser admin = adminUserMapper.selectOne(
				new LambdaQueryWrapper<AdminUser>().eq(AdminUser::getAccount, account));
		if (admin != null) {
			if (!encoder.matches(password, admin.getPassword())) {
				// 同上：管理员账号的存在性也不应通过文案泄露
				return Result.fail("账号或密码错误");
			}
			return issueTokens(account, "admin", "登录成功");
		}
		return Result.fail("账号或密码错误");
	}

	@Override
	public Result adminLogin(String account, String password) {
		if (account == null || account.isBlank() || password == null || password.isBlank()) {
			return Result.fail("请输入账号和密码");
		}
		account = account.trim();
		AdminUser admin = adminUserMapper.selectOne(
				new LambdaQueryWrapper<AdminUser>().eq(AdminUser::getAccount, account));
		if (admin == null) {
			return Result.fail("账号不存在或无后台权限");
		}
		if (!encoder.matches(password, admin.getPassword())) {
			return Result.fail("密码错误");
		}
		return issueTokens(account, "admin", "登录成功");
	}

	/**
	 * 签发 access + refresh 双令牌。data 回带账号（兼容原前端读 data 取账号的约定）。
	 */
	private Result issueTokens(String account, String role, String message) {
		String access = JwtUtil.issue(account, role, "access", ACCESS_TTL);
		String refresh = JwtUtil.issue(account, role, "refresh", REFRESH_TTL);
		return Result.ok(access, refresh, message, account);
	}

	/** 账号角色：后台管理员优先，否则取 app_user.role，兜底 "user" */
	private String roleOf(String account) {
		if (account == null) return "user";
		if (adminUserMapper.selectCount(
				new LambdaQueryWrapper<AdminUser>().eq(AdminUser::getAccount, account)) > 0) {
			return "admin";
		}
		User u = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getAccount, account));
		return (u != null && u.getRole() != null && !u.getRole().isEmpty()) ? u.getRole() : "user";
	}

	/** 发送邮箱注册验证码（未配 SMTP 时 EmailCodeService 走演示模式，验证码随 data 返回） */
	@Override
	public Result sendEmailCode(String email) {
		return emailCodeService.send(email);
	}

	/**
	 * 邮箱验证码注册：独立于图形验证码通道，校验一次性邮箱码后建号。
	 * 与 register 相同的账号/密码规则，额外校验邮箱唯一并写入 app_user.email。
	 */
	@Override
	public Result registerByEmail(String account, String password, String email, String emailCode) {
		String mail = email == null ? "" : email.trim().toLowerCase();
		if (!EMAIL_RE.matcher(mail).matches()) {
			return Result.fail("请输入有效的邮箱地址");
		}
		String err = emailCodeService.consume(mail, emailCode);
		if (err != null) return Result.fail(err);

		String acc = account == null ? "" : account.trim();
		if (acc.length() < 3 || acc.length() > 64) {
			return Result.fail("账号长度需为 3-64 位");
		}
		if (password == null || password.length() < 6 || password.length() > 15) {
			return Result.fail("密码长度需为 6-15 位");
		}
		Long byAccount = userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getAccount, acc));
		if (byAccount != null && byAccount > 0) {
			return Result.fail("该账号已注册，请直接登录");
		}
		Long byEmail = userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getEmail, mail));
		if (byEmail != null && byEmail > 0) {
			return Result.fail("该邮箱已被使用，请直接登录或更换邮箱");
		}

		User user = new User();
		user.setAccount(acc);
		user.setPassword(encoder.encode(password));
		user.setNickname(acc);
		user.setEmail(mail);
		user.setRole("user");
		try {
			userMapper.insert(user);
		} catch (DuplicateKeyException dke) {
			return Result.fail("该账号已注册，请直接登录");
		}
		return issueTokens(acc, roleOf(acc), "邮箱注册成功");
	}

	/**
	 * 演示级第三方登录：不对接真实 OAuth，按 provider 用固定演示账号一键登录。
	 * 账号不存在则自动注册（BCrypt 随机口令，用户无法用密码登录，只能走第三方入口），
	 * 这样每个平台对应独立账号，收藏 / 足迹 / 成就互不串号。
	 */
	@Override
	public Result socialLogin(String provider) {
		String p = provider == null ? "" : provider.trim().toLowerCase();
		String account;
		String nickname;
		switch (p) {
			case "qq" -> { account = "qq@boonie.demo"; nickname = "QQ侠客"; }
			case "wechat", "wx" -> { account = "wechat@boonie.demo"; nickname = "微信侠客"; }
			case "email", "mail" -> { account = "email@boonie.demo"; nickname = "邮箱侠客"; }
			default -> { return Result.fail("暂不支持的登录方式"); }
		}
		User user = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getAccount, account));
		if (user == null) {
			user = new User();
			user.setAccount(account);
			user.setPassword(encoder.encode(UUID.randomUUID().toString())); // 随机口令，不可密码登录
			user.setNickname(nickname);
			user.setRole("user");
			try {
				userMapper.insert(user);
			} catch (DuplicateKeyException ignored) {
				// 并发首次登录撞唯一键：忽略，下方照常签发令牌
			}
		}
		return issueTokens(account, "user", "第三方登录成功");
	}

	@Override
	public Result refresh(String refreshToken) {
		JwtUtil.Claims claims = JwtUtil.verifyType(refreshToken, "refresh");
		if (claims == null || isBlacklisted(claims.jti)) {
			return Result.fail("登录已过期，请重新登录");
		}
		// 刷新令牌轮换：旧的拉黑，下发新的 access + refresh
		blacklist(claims);
		String role = roleOf(claims.account);
		return issueTokens(claims.account, role, "刷新成功");
	}

	@Override
	public Result logout(String token, String refreshToken) {
		blacklist(JwtUtil.verify(token));
		blacklist(JwtUtil.verify(refreshToken));
		return Result.ok("已退出登录");
	}

	/** 把令牌 jti 写入黑名单（持久化）。已存在则忽略，幂等。 */
	private void blacklist(JwtUtil.Claims claims) {
		if (claims == null || claims.jti == null) return;
		Long exists = blacklistMapper.selectCount(
				new LambdaQueryWrapper<TokenBlacklist>().eq(TokenBlacklist::getJti, claims.jti));
		if (exists != null && exists > 0) return;
		TokenBlacklist row = new TokenBlacklist();
		row.setJti(claims.jti);
		row.setExp(claims.exp);
		row.setType(claims.type);
		row.setCreatedAt(java.time.LocalDateTime.now());
		try {
			blacklistMapper.insert(row);
		} catch (org.springframework.dao.DuplicateKeyException ignored) {
			// 并发登出撞唯一键：无所谓，已在库
		}
		// 顺带清理自然过期的条目，避免表无限膨胀（令牌过期后 verify 本就拒绝，留着无意义）
		blacklistMapper.delete(new LambdaQueryWrapper<TokenBlacklist>()
				.lt(TokenBlacklist::getExp, System.currentTimeMillis()));
	}

	/** 查库判断 jti 是否已拉黑且未到期 */
	private boolean isBlacklisted(String jti) {
		if (jti == null) return false;
		Long count = blacklistMapper.selectCount(
				new LambdaQueryWrapper<TokenBlacklist>()
						.eq(TokenBlacklist::getJti, jti)
						.gt(TokenBlacklist::getExp, System.currentTimeMillis()));
		return count != null && count > 0;
	}

	@Override
	public boolean isTokenValid(String token) {
		JwtUtil.Claims claims = JwtUtil.verifyType(token, "access");
		return claims != null && !isBlacklisted(claims.jti);
	}

	@Override
	public String getAccount(String token) {
		JwtUtil.Claims claims = JwtUtil.verifyType(token, "access");
		return claims == null ? null : claims.account;
	}

	@Override
	public String getRole(String token) {
		String account = getAccount(token);
		if (account == null) return null;
		// 角色仍以数据库为准：后台账号存在于 admin_user 表即视为管理员；手改 localStorage 无效
		if (adminUserMapper.selectCount(
				new LambdaQueryWrapper<AdminUser>().eq(AdminUser::getAccount, account)) > 0) {
			return "admin";
		}
		User u = userMapper.selectOne(
				new LambdaQueryWrapper<User>().eq(User::getAccount, account));
		return u == null ? null : u.getRole();
	}

	@Override
	public boolean isAdmin(String token) {
		// 与管理员判定保持一致：账号存在于 admin_user 表即视为后台管理员
		return "admin".equals(getRole(token));
	}

	/**
	 * 验证码获取限流：固定窗口到期整体清空，避免 Map 长期膨胀。
	 */
	private synchronized boolean allowCaptchaRequest(String ip) {
		long now = System.currentTimeMillis();
		if (now - captchaWindowStart > CAPTCHA_IP_WINDOW_MS) {
			captchaIpHits.clear();
			captchaWindowStart = now;
		}
		String key = ip == null ? "unknown" : ip;
		long[] slot = captchaIpHits.computeIfAbsent(key, k -> new long[1]);
		if (slot[0] >= CAPTCHA_IP_MAX) {
			log.warn("验证码获取被限流：ip={}，窗口内已达 {} 次", key, slot[0]);
			return false;
		}
		slot[0]++;
		return true;
	}

	/**
	 * 绘制水墨风图形验证码
	 * 宣纸底色 + 噪点 + 干扰弧线 + 楷体旋转字符，输出 data:image/png;base64
	 */
	private String drawCaptcha(String code) throws Exception {
		int width = 132;
		int height = 46;
		BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = img.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

		// 宣纸底
		g.setColor(new Color(244, 241, 232));
		g.fillRect(0, 0, width, height);

		// 噪点（淡墨）
		for (int i = 0; i < 90; i++) {
			g.setColor(new Color(61 + random.nextInt(50), 80 + random.nextInt(50), 75 + random.nextInt(50)));
			g.fillRect(random.nextInt(width), random.nextInt(height), 2, 2);
		}

		// 干扰弧线（水墨笔意）
		for (int i = 0; i < 3; i++) {
			g.setColor(INK_COLORS[random.nextInt(INK_COLORS.length)]);
			g.setStroke(new BasicStroke(1.4f));
			int x = random.nextInt(30);
			int y = random.nextInt(16);
			int w = 60 + random.nextInt(60);
			int h = 20 + random.nextInt(20);
			g.drawArc(x, y, w, h, random.nextInt(60), 120 + random.nextInt(100));
		}

		// 逐字符绘制（楷体，随机旋转 + 水墨配色）
		Font font = new Font("KaiTi", Font.BOLD, 28);
		if (!font.getFamily().equals("KaiTi")) {
			font = new Font("Serif", Font.BOLD, 28);
		}
		g.setFont(font);
		int x = 12;
		for (int i = 0; i < code.length(); i++) {
			g.setColor(INK_COLORS[random.nextInt(INK_COLORS.length)]);
			double theta = (random.nextInt(50) - 25) * Math.PI / 180;
			int charX = x + i * 27;
			int charY = 32 + random.nextInt(5);
			g.rotate(theta, charX + 8, charY - 12);
			g.drawString(String.valueOf(code.charAt(i)), charX, charY);
			g.rotate(-theta, charX + 8, charY - 12);
		}

		g.dispose();

		ByteArrayOutputStream baos = new ByteArrayOutputStream();
		ImageIO.write(img, "png", baos);
		return "data:image/png;base64," + Base64.getEncoder().encodeToString(baos.toByteArray());
	}

	/** 验证码缓存条目 */
	private static class CodeEntry {
		final String code;
		final long expireAt;
		final long issuedAt;
		int wrongAttempts = 0;

		CodeEntry(String code, long expireAt, long issuedAt) {
			this.code = code;
			this.expireAt = expireAt;
			this.issuedAt = issuedAt;
		}
	}
}
