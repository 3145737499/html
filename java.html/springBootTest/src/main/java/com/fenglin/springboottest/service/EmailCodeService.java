package com.fenglin.springboottest.service;

import com.fenglin.springboottest.common.Result;
import com.fenglin.springboottest.mail.MailService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * 邮箱验证码服务：把 mail/MailService（此前是死代码）接入注册流程。
 *
 * 设计取舍：
 * - 未配置 SMTP 授权码（spring.mail.username / password 为空）或真实发送失败时，
 *   降级为「演示模式」：把 6 位验证码随响应 data.demoCode 返回给前端直接展示，
 *   保证无外部凭证也能完整走通邮箱注册流程；配置了凭证则真实投递且不回传验证码。
 * - 内存缓存：5 分钟有效、同一邮箱 60 秒重发间隔、最多错 5 次、校验通过即作废（一次性）。
 */
@Service
public class EmailCodeService {

	private static final Pattern EMAIL_RE =
			Pattern.compile("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$");
	private static final long TTL = 5 * 60 * 1000L;
	private static final long RESEND_INTERVAL = 60 * 1000L;
	private static final int MAX_WRONG = 5;

	/** email -> 验证码条目 */
	private final Map<String, CodeEntry> cache = new ConcurrentHashMap<>();
	private final Random random = new Random();

	@Autowired private MailService mailService;

	@Value("${spring.mail.username:}")
	private String smtpUser;
	@Value("${spring.mail.password:}")
	private String smtpPassword;

	/** 发送验证码；返回 data: { demo:boolean, demoCode?:string } */
	public Result send(String rawEmail) {
		String email = rawEmail == null ? "" : rawEmail.trim().toLowerCase();
		if (!EMAIL_RE.matcher(email).matches()) {
			return Result.fail("请输入有效的邮箱地址");
		}
		long now = System.currentTimeMillis();
		CodeEntry old = cache.get(email);
		if (old != null && now - old.issuedAt < RESEND_INTERVAL) {
			long wait = (RESEND_INTERVAL - (now - old.issuedAt)) / 1000 + 1;
			return Result.fail("发送过于频繁，请 " + wait + " 秒后再试");
		}
		String code = String.format("%06d", random.nextInt(1000000));
		boolean delivered = hasSmtpCredential() && mailService.sendCode(email, code);
		cache.put(email, new CodeEntry(code, now + TTL, now));

		Map<String, Object> data = new HashMap<>();
		data.put("demo", !delivered);
		if (!delivered) data.put("demoCode", code); // 演示模式：不下发真实邮件，把码交给前端展示
		Result r = Result.ok(delivered
				? "验证码已发送至 " + email + "，五分钟内有效"
				: "演示模式：未配置邮箱服务，验证码已在下方显示");
		r.setData(data);
		return r;
	}

	/** 校验并消费验证码；返回 null 表示通过，否则返回错误文案 */
	public String consume(String rawEmail, String input) {
		String email = rawEmail == null ? "" : rawEmail.trim().toLowerCase();
		if (input == null || input.trim().isEmpty()) return "请输入邮箱验证码";
		CodeEntry entry = cache.get(email);
		long now = System.currentTimeMillis();
		if (entry == null || entry.expireAt < now) {
			cache.remove(email);
			return "验证码已失效，请重新获取";
		}
		if (entry.wrongAttempts >= MAX_WRONG) {
			cache.remove(email);
			return "验证码错误次数过多，请重新获取";
		}
		if (!entry.code.equals(input.trim())) {
			entry.wrongAttempts++;
			return "邮箱验证码错误，请重试";
		}
		cache.remove(email); // 一次性
		return null;
	}

	private boolean hasSmtpCredential() {
		return smtpUser != null && !smtpUser.isBlank()
				&& smtpPassword != null && !smtpPassword.isBlank();
	}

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
