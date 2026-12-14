package com.fenglin.springboottest.service;

import com.fenglin.springboottest.common.Result;

/**
 * 个人中心服务：收藏 / 浏览足迹 / 我的留句 / 积分等级
 */
public interface ProfileService {

	/**
	 * 个人中心汇总（一次拿齐）
	 * -> data: { account, nickname, role, points, level, levelProgress,
	 *            stats:{favorites,visits,poems},
	 *            favorites:[ItemVO], visits:[{...ItemVO,times,visitedAt}],
	 *            poems:[{id,content,source,createdAt}] }
	 */
	Result summary(String account);

	/** 收藏/取消收藏（toggle），返回 { favorited:boolean, count:long } */
	Result toggleFavorite(String account, Long itemId);

	/** 是否已收藏某条目 */
	Result isFavorite(String account, Long itemId);

	/** 记录一次浏览足迹（同一条目累加次数） */
	Result recordVisit(String account, Long itemId);

	/**
	 * 成就徽章墙：基于收藏/足迹/留句/积分/注册时长判定的收集向成就（无惩罚）。
	 * -> data: { unlocked:int, total:int, items:[{code,name,desc,icon,unlocked,progress,current,target}] }
	 * 注：听雨类成就由前端读本地最高分单独补入，不在此接口。
	 */
	Result achievements(String account);
}
