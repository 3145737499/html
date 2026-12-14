package com.fenglin.springboottest.common;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 轻量 JWT 工具（HMAC-SHA256），零外部依赖，只用 JDK + Jackson（spring-boot-starter-web 自带）。
 *
 * 为什么不引 jjwt：本项目开机重置 target、Maven 依赖靠 .m2 缓存，新增依赖需要联网下载，
 * 在无网/弱网环境会直接编译失败。手写 JWT 只有百来行，稳定可控。
 *
 * 签名密钥必须【跨重启稳定】，否则一重启旧 token 全部失效，就失去「换 JWT 不再掉线」的意义。
 * 因此默认用一个固定密钥，可通过 -Dboonie.jwt.secret=xxx 或环境变量 BOONIE_JWT_SECRET 覆盖。
 * 生产部署请务必覆盖成自己的随机密钥。
 */
public final class JwtUtil {

	private static final ObjectMapper MAPPER = new ObjectMapper();
	private static final String HMAC_ALG = "HmacSHA256";
	private static final String HEADER_B64 = b64("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
	private static final byte[] SECRET = resolveSecret();

	private JwtUtil() {}

	private static byte[] resolveSecret() {
		String s = System.getProperty("boonie.jwt.secret");
		if (s == null || s.isBlank()) s = System.getenv("BOONIE_JWT_SECRET");
		if (s == null || s.isBlank()) s = "boonie-yanyu-ge-stable-secret-2026-change-me-in-prod";
		return s.getBytes(StandardCharsets.UTF_8);
	}

	private static String b64(byte[] bytes) {
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	private static byte[] unb64(String s) {
		return Base64.getUrlDecoder().decode(s);
	}

	private static byte[] hmac(String data) {
		try {
			Mac mac = Mac.getInstance(HMAC_ALG);
			mac.init(new SecretKeySpec(SECRET, HMAC_ALG));
			return mac.doFinal(data.getBytes(StandardCharsets.US_ASCII));
		} catch (Exception e) {
			throw new IllegalStateException("HMAC-SHA256 初始化失败", e);
		}
	}

	/** 签发令牌。type 取 "access" / "refresh"。 */
	public static String issue(String account, String role, String type, long ttlMs) {
		long now = System.currentTimeMillis();
		Map<String, Object> claims = new LinkedHashMap<>();
		claims.put("sub", account);
		claims.put("role", role == null ? "" : role);
		claims.put("typ", type);
		claims.put("jti", UUID.randomUUID().toString());
		claims.put("iat", now);
		claims.put("exp", now + ttlMs);
		try {
			String payload = b64(MAPPER.writeValueAsBytes(claims));
			String signingInput = HEADER_B64 + "." + payload;
			return signingInput + "." + b64(hmac(signingInput));
		} catch (Exception e) {
			throw new IllegalStateException("JWT 签名失败", e);
		}
	}

	/** 验签 + 过期校验，失败返回 null。 */
	public static Claims verify(String token) {
		if (token == null || token.isBlank()) return null;
		String[] parts = token.split("\\.", -1);
		if (parts.length != 3) return null;
		String signingInput = parts[0] + "." + parts[1];
		byte[] actual;
		try {
			actual = unb64(parts[2]);
		} catch (Exception e) {
			return null;
		}
		if (!MessageDigest.isEqual(hmac(signingInput), actual)) return null;
		try {
			Map<String, Object> m = MAPPER.readValue(unb64(parts[1]), new TypeReference<Map<String, Object>>() {});
			Claims c = new Claims();
			c.account = str(m.get("sub"));
			c.role = str(m.get("role"));
			c.type = str(m.get("typ"));
			c.jti = str(m.get("jti"));
			c.exp = num(m.get("exp"));
			if (c.account == null || c.account.isEmpty() || c.exp <= System.currentTimeMillis()) return null;
			return c;
		} catch (Exception e) {
			return null;
		}
	}

	/** 验签并限定令牌类型。 */
	public static Claims verifyType(String token, String expectedType) {
		Claims c = verify(token);
		if (c == null || !expectedType.equals(c.type)) return null;
		return c;
	}

	private static String str(Object o) {
		return o == null ? null : String.valueOf(o);
	}

	private static long num(Object o) {
		return o instanceof Number ? ((Number) o).longValue() : 0L;
	}

	/** 解析出的声明。 */
	public static final class Claims {
		public String account;
		public String role;
		public String type;
		public String jti;
		public long exp;
	}
}
