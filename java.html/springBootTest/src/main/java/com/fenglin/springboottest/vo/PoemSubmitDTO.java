package com.fenglin.springboottest.vo;

import lombok.Data;

/**
 * 留句提交体：{ content, source }
 */
@Data
public class PoemSubmitDTO {

	/** 诗句内容 */
	private String content;

	/** 出处 / 署名（可空） */
	private String source;

	/** 提交账号（可空，登录用户由前端附带以归属「我的留句」；后端以令牌为准，忽略伪造值） */
	private String account;
}
