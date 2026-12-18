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

	/** 上报听雨成绩（只保留历史最高分），返回 { best:int, isNewRecord:boolean } */
	Result reportRain(String account, Integer score);

	/** 修改昵称（1-20 字，去除首尾空白），返回新昵称 */
	Result updateNickname(String account, String nickname);

	/**
	 * 成就徽章墙：基于收藏/足迹/留句/积分/注册时长/听雨最高分判定的收集向成就（无惩罚）。
	 * -> data: { unlocked:int, total:int, items:[{code,name,desc,icon,unlocked,progress,current,target}] }
	 * 听雨知音徽章已后端化，读 app_rain_score 的历史最高分（不再依赖前端 localStorage）。
	 */
	Result achievements(String account);
}
