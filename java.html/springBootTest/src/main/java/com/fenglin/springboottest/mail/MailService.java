package com.fenglin.springboottest.mail;

import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

/**
 * 邮件发送服务（QQ 邮箱 SMTP）
 * - 通过 JavaMailSender 向用户邮箱投递注册验证码
 * - 若未配置 QQ 邮箱 / 授权码导致发送失败，会回退把验证码打印到控制台，保证演示流程仍可走通
 */
@Service
public class MailService {

	private static final Logger log = LoggerFactory.getLogger(MailService.class);

	@Autowired
	private JavaMailSender mailSender;

	@Value("${spring.mail.username:}")
	private String from;

	@Value("${app.mail.from-name:离恨烟·烟雨阁}")
	private String fromName;

	/** 发送注册验证码邮件；返回 true 表示已真实投递，false 表示发送失败（回退控制台） */
	public boolean sendCode(String to, String code) {
		String subject = "【离恨烟·烟雨阁】你的入阁验证码";
		String html = buildHtml(code);
		try {
			MimeMessage message = mailSender.createMimeMessage();
			MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
			if (from != null && !from.isBlank()) {
				try {
					helper.setFrom(from, fromName);
				} catch (Exception e) {
					log.warn("[邮件] 设置发件人失败，使用默认发件人：{}", e.getMessage());
				}
			}
			helper.setTo(to);
			helper.setSubject(subject);
			helper.setText(html, true);
			mailSender.send(message);
			log.info("[邮件] 验证码已成功发送至 {} : {}", to, code);
			return true;
		} catch (MailException e) {
			// 未配置授权码 / 鉴权失败等：回退到控制台，方便本地演示
			log.warn("[邮件] 发送失败（请检查 spring.mail.username / spring.mail.password 授权码配置）：{}", e.getMessage());
			log.info("[邮件-回退] 验证码 {} 请手动告知用户 {}（演示环境未真实发送）", code, to);
		} catch (Exception e) {
			log.warn("[邮件] 构造邮件异常：{}，验证码 {} 已回退打印到控制台", e.getMessage(), code);
		}
		return false;
	}

	/** 构建验证码邮件 HTML 内容（水墨 · 离恨烟烟雨阁主题） */
	private String buildHtml(String code) {
		return """
			<div style="max-width:480px;margin:0 auto;padding:28px;font-family:'PingFang SC','Microsoft YaHei',serif;background:#f5efe1;border-radius:6px;color:#3d504b;border:1px solid #d9cdb4;">
			  <div style="text-align:center;font-size:21px;letter-spacing:6px;color:#3d504b;">☂ 离恨烟 · 烟雨阁</div>
			  <div style="margin:14px auto 0;width:60px;height:2px;background:#a37f3d;"></div>
			  <p style="margin-top:22px;font-size:15px;line-height:1.9;">阁下正在申请入阁通牒，本次的入阁验证码如下：</p>
			  <div style="margin:18px 0;padding:20px 0;text-align:center;background:#eae0cc;border-top:1px solid #c9b995;border-bottom:1px solid #c9b995;">
			    <span style="font-size:32px;font-weight:700;letter-spacing:10px;color:#b3362b;">%s</span>
			  </div>
			  <p style="font-size:13px;color:#6f7d75;line-height:1.9;">验证码五分钟内有效，请勿示人。若非本人操作，且当窗外烟雨未歇，忽略此笺即可。</p>
			  <p style="font-size:12px;color:#9a9a8c;margin-top:24px;text-align:center;letter-spacing:2px;">烟水茫茫 · 离恨绵绵</p>
			</div>
			""".formatted(code);
	}
}
