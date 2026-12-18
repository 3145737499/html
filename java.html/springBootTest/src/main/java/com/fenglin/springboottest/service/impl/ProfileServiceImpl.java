package com.fenglin.springboottest.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fenglin.springboottest.common.Result;
import com.fenglin.springboottest.entity.AppItem;
import com.fenglin.springboottest.entity.Category;
import com.fenglin.springboottest.entity.Favorite;
import com.fenglin.springboottest.entity.Poem;
import com.fenglin.springboottest.entity.RainScore;
import com.fenglin.springboottest.entity.User;
import com.fenglin.springboottest.entity.Visit;
import com.fenglin.springboottest.mapper.AppItemMapper;
import com.fenglin.springboottest.mapper.CategoryMapper;
import com.fenglin.springboottest.mapper.FavoriteMapper;
import com.fenglin.springboottest.mapper.PoemMapper;
import com.fenglin.springboottest.mapper.RainScoreMapper;
import com.fenglin.springboottest.mapper.UserMapper;
import com.fenglin.springboottest.mapper.VisitMapper;
import com.fenglin.springboottest.service.ProfileService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 个人中心实现
 * - 收藏 / 足迹存表（幂等，账号维度隔离）
 * - 我的留句按 app_poem.account 归属
 * - 积分纯计算不存表：收藏×10 + 足迹藏品×3 + 留句×15；等级按积分区间
 */
@Service
public class ProfileServiceImpl implements ProfileService {

	private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

	@Autowired private UserMapper userMapper;
	@Autowired private AppItemMapper itemMapper;
	@Autowired private CategoryMapper categoryMapper;
	@Autowired private FavoriteMapper favoriteMapper;
	@Autowired private VisitMapper visitMapper;
	@Autowired private PoemMapper poemMapper;
	@Autowired private RainScoreMapper rainScoreMapper;

	@Override
	public Result summary(String account) {
		// 账户基本信息
		User user = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getAccount, account));
		String nickname = user != null && user.getNickname() != null && !user.getNickname().isEmpty()
				? user.getNickname() : account;
		String role = user != null && user.getRole() != null ? user.getRole() : "user";

		// 分类编码映射（ItemVO.category 用）
		Map<Long, String> codeById = new HashMap<>();
		for (Category c : categoryMapper.selectList(null)) codeById.put(c.getId(), c.getCode());
		Map<Long, AppItem> itemById = itemMapper.selectList(null).stream()
				.collect(Collectors.toMap(AppItem::getId, Function.identity(), (a, b) -> a));

		// 收藏（按收藏时间倒序）
		List<Favorite> favs = favoriteMapper.selectList(
				new LambdaQueryWrapper<Favorite>().eq(Favorite::getAccount, account)
						.orderByDesc(Favorite::getCreatedAt));
		List<Map<String, Object>> favorites = new ArrayList<>();
		for (Favorite f : favs) {
			AppItem it = itemById.get(f.getItemId());
			if (it == null) continue; // 藏品已删除，跳过
			favorites.add(itemMap(it, codeById));
		}

		// 足迹（按最近访问倒序，带次数与时间）
		List<Visit> visits = visitMapper.selectList(
				new LambdaQueryWrapper<Visit>().eq(Visit::getAccount, account)
						.orderByDesc(Visit::getUpdatedAt).last("LIMIT 50"));
		List<Map<String, Object>> visitList = new ArrayList<>();
		for (Visit v : visits) {
			AppItem it = itemById.get(v.getItemId());
			if (it == null) continue;
			Map<String, Object> m = itemMap(it, codeById);
			m.put("times", v.getTimes() == null ? 1 : v.getTimes());
			m.put("visitedAt", v.getUpdatedAt() == null ? "" : v.getUpdatedAt().format(FMT));
			visitList.add(m);
		}

		// 我的留句（按账号归属，倒序）
		List<Poem> poems = poemMapper.selectList(
				new LambdaQueryWrapper<Poem>().eq(Poem::getAccount, account)
						.orderByDesc(Poem::getCreatedAt).last("LIMIT 50"));
		List<Map<String, Object>> poemList = new ArrayList<>();
		for (Poem p : poems) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("id", p.getId());
			m.put("content", p.getContent());
			m.put("source", p.getSource());
			m.put("createdAt", p.getCreatedAt() == null ? "" : p.getCreatedAt().format(FMT));
			poemList.add(m);
		}

		// 积分与等级（纯计算）
		int points = favorites.size() * 10 + visitList.size() * 3 + poemList.size() * 15;
		Map<String, Object> level = levelOf(points);

		Map<String, Object> stats = new LinkedHashMap<>();
		stats.put("favorites", favorites.size());
		stats.put("visits", visitList.size());
		stats.put("poems", poemList.size());

		Map<String, Object> data = new LinkedHashMap<>();
		data.put("account", account);
		data.put("nickname", nickname);
		data.put("role", role);
		data.put("points", points);
		data.put("level", level.get("name"));
		data.put("levelProgress", level.get("progress"));
		data.put("nextPoints", level.get("nextPoints"));
		data.put("stats", stats);
		data.put("favorites", favorites);
		data.put("visits", visitList);
		data.put("poems", poemList);

		Result r = Result.ok("ok");
		r.setData(data);
		return r;
	}

	@Override
	public Result toggleFavorite(String account, Long itemId) {
		if (itemId == null || itemId < 1) return Result.fail("藏品不存在");
		if (itemMapper.selectById(itemId) == null) return Result.fail("藏品不存在或已被雨打风吹去");
		Favorite exist = favoriteMapper.selectOne(
				new LambdaQueryWrapper<Favorite>().eq(Favorite::getAccount, account).eq(Favorite::getItemId, itemId));
		boolean favorited;
		if (exist != null) {
			favoriteMapper.deleteById(exist.getId());
			favorited = false;
		} else {
			Favorite f = new Favorite();
			f.setAccount(account);
			f.setItemId(itemId);
			f.setCreatedAt(LocalDateTime.now());
			favoriteMapper.insert(f);
			favorited = true;
		}
		long count = favoriteMapper.selectCount(new LambdaQueryWrapper<Favorite>().eq(Favorite::getAccount, account));
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("favorited", favorited);
		data.put("count", count);
		Result r = Result.ok(favorited ? "已收藏" : "已取消收藏");
		r.setData(data);
		return r;
	}

	@Override
	public Result isFavorite(String account, Long itemId) {
		if (itemId == null) {
			Result r = Result.ok("ok");
			r.setData(mapOf("favorited", false));
			return r;
		}
		Long cnt = favoriteMapper.selectCount(
				new LambdaQueryWrapper<Favorite>().eq(Favorite::getAccount, account).eq(Favorite::getItemId, itemId));
		Result r = Result.ok("ok");
		r.setData(mapOf("favorited", cnt != null && cnt > 0));
		return r;
	}

	@Override
	public Result recordVisit(String account, Long itemId) {
		if (itemId == null || itemId < 1) return Result.fail("藏品不存在");
		if (itemMapper.selectById(itemId) == null) return Result.fail("藏品不存在");
		Visit exist = visitMapper.selectOne(
				new LambdaQueryWrapper<Visit>().eq(Visit::getAccount, account).eq(Visit::getItemId, itemId));
		long now = System.currentTimeMillis();
		if (exist != null) {
			// 同一分钟内重复打开不累加，避免刷新刷次数
			if (exist.getUpdatedAt() == null || now - exist.getUpdatedAt().atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() > 60_000L) {
				exist.setTimes((exist.getTimes() == null ? 1 : exist.getTimes()) + 1);
			}
			exist.setUpdatedAt(LocalDateTime.now());
			visitMapper.updateById(exist);
		} else {
			Visit v = new Visit();
			v.setAccount(account);
			v.setItemId(itemId);
			v.setTimes(1);
			v.setCreatedAt(LocalDateTime.now());
			v.setUpdatedAt(LocalDateTime.now());
			visitMapper.insert(v);
		}
		return Result.ok("足迹已记入");
	}

	/** 修改昵称：1-20 字，trim，回写 app_user.nickname */
	@Override
	public Result updateNickname(String account, String nickname) {
		if (nickname == null || (nickname = nickname.trim()).isEmpty()) {
			return Result.fail("昵称不能为空");
		}
		if (nickname.length() > 20) {
			return Result.fail("昵称不能超过 20 字");
		}
		User user = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getAccount, account));
		if (user == null) return Result.fail("账号不存在");
		user.setNickname(nickname);
		user.setUpdatedAt(LocalDateTime.now());
		userMapper.updateById(user);
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("nickname", nickname);
		Result r = Result.ok("昵称已更新");
		r.setData(data);
		return r;
	}

	/**
	 * 上报听雨成绩：只保留历史最高分（幂等，取 max）。
	 * 后端判定，不再信任前端 localStorage —— 换端同步、不可伪造。
	 */
	@Override
	public Result reportRain(String account, Integer score) {
		int s = score == null ? 0 : Math.max(0, Math.min(score, 1_000_000));
		RainScore row = rainScoreMapper.selectOne(
				new LambdaQueryWrapper<RainScore>().eq(RainScore::getAccount, account));
		int old = row == null ? 0 : (int) nz(row.getBest());
		boolean isNewRecord = s > old;
		if (row == null) {
			RainScore r = new RainScore();
			r.setAccount(account);
			r.setBest(s);
			r.setCreatedAt(LocalDateTime.now());
			r.setUpdatedAt(LocalDateTime.now());
			rainScoreMapper.insert(r);
		} else if (isNewRecord) {
			row.setBest(s);
			row.setUpdatedAt(LocalDateTime.now());
			rainScoreMapper.updateById(row);
		}
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("best", Math.max(old, s));
		data.put("isNewRecord", isNewRecord);
		Result r = Result.ok("ok");
		r.setData(data);
		return r;
	}

	/** 藏品 -> 前端卡片字段 */
	private Map<String, Object> itemMap(AppItem it, Map<Long, String> codeById) {
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("id", it.getId());
		m.put("category", codeById.get(it.getCategoryId()));
		m.put("ic", it.getIcon());
		m.put("title", it.getTitle());
		m.put("desc", it.getSummary());
		return m;
	}

	/** 积分区间 -> 称号与进度（进入下一级还差多少分） */
	private Map<String, Object> levelOf(int points) {
		String name;
		int next;
		if (points < 30) { name = "初入江湖"; next = 30; }
		else if (points < 90) { name = "小有名气"; next = 90; }
		else if (points < 180) { name = "名动一方"; next = 180; }
		else { name = "一代宗师"; next = -1; }
		Map<String, Object> m = new LinkedHashMap<>();
		m.put("name", name);
		m.put("nextPoints", next);
		double progress = next < 0 ? 100d : Math.min(100d, points * 100d / next);
		m.put("progress", Math.round(progress));
		return m;
	}

	/* ================= 成就徽章墙 ================= */

	/** 成就定义：code, 名称, 描述, 图标(emoji), 指标, 目标值。无惩罚，慢慢攒即可。 */
	private static final class AchievementDef {
		final String code, name, desc, icon, metric;
		final int target;
		AchievementDef(String code, String name, String desc, String icon, String metric, int target) {
			this.code = code; this.name = name; this.desc = desc;
			this.icon = icon; this.metric = metric; this.target = target;
		}
	}

	private static final List<AchievementDef> ACHIEVEMENTS = List.of(
			new AchievementDef("first", "初入江湖", "入阁拾遗，江湖从此有你一笔", "🎐", "favorites", 1),
			new AchievementDef("collect3", "拾遗成癖", "珍藏三件心仪之物", "🧧", "favorites", 3),
			new AchievementDef("collect8", "藏阁大家", "珍藏八件，卷轴盈架", "🏮", "favorites", 8),
			new AchievementDef("read5", "展卷有得", "展卷阅读五件藏品", "📖", "visits", 5),
			new AchievementDef("read15", "行万里路", "足迹遍及十五件藏品", "🗺️", "visits", 15),
			new AchievementDef("poem1", "诗心初动", "于众声诗笺留下一句", "🖋️", "poems", 1),
			new AchievementDef("poem5", "诗酒风流", "留下五句，与古人唱和", "🍃", "poems", 5),
			new AchievementDef("qi30", "文气初成", "积攒三十文气", "✨", "points", 30),
			new AchievementDef("qi100", "名动一方", "积攒百文气，声名渐起", "🎖️", "points", 100),
			new AchievementDef("rain", "听雨知音", "伞下听雨得六百分，忙里偷闲", "☂️", "rain", 600),
			new AchievementDef("veteran", "江湖故人", "入阁已满三十日", "🏯", "days", 30)
	);

	@Override
	public Result achievements(String account) {
		// 各项指标（count 查询，轻量）
		long favorites = nz(favoriteMapper.selectCount(
				new LambdaQueryWrapper<Favorite>().eq(Favorite::getAccount, account)));
		long visits = nz(visitMapper.selectCount(
				new LambdaQueryWrapper<Visit>().eq(Visit::getAccount, account)));
		long poems = nz(poemMapper.selectCount(
				new LambdaQueryWrapper<Poem>().eq(Poem::getAccount, account)));
		long points = favorites * 10 + visits * 3 + poems * 15;

		RainScore rainRow = rainScoreMapper.selectOne(
				new LambdaQueryWrapper<RainScore>().eq(RainScore::getAccount, account));
		long rainBest = rainRow == null ? 0 : nz(rainRow.getBest());

		User user = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getAccount, account));
		long days = user != null && user.getCreatedAt() != null
				? java.time.temporal.ChronoUnit.DAYS.between(user.getCreatedAt().toLocalDate(), LocalDate.now())
				: 0;

		List<Map<String, Object>> items = new ArrayList<>();
		int unlocked = 0;
		for (AchievementDef d : ACHIEVEMENTS) {
			long current = switch (d.metric) {
				case "favorites" -> favorites;
				case "visits" -> visits;
				case "poems" -> poems;
				case "points" -> points;
				case "rain" -> rainBest;
				case "days" -> days;
				default -> 0;
			};
			boolean got = current >= d.target;
			if (got) unlocked++;
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("code", d.code);
			m.put("name", d.name);
			m.put("desc", d.desc);
			m.put("icon", d.icon);
			m.put("unlocked", got);
			m.put("current", current);
			m.put("target", d.target);
			m.put("progress", (int) Math.min(100, current * 100 / d.target));
			items.add(m);
		}

		Map<String, Object> data = new LinkedHashMap<>();
		data.put("items", items);
		data.put("unlocked", unlocked);
		data.put("total", ACHIEVEMENTS.size());
		Result r = Result.ok("ok");
		r.setData(data);
		return r;
	}

	private long nz(Long v) { return v == null ? 0L : v; }
	private long nz(Integer v) { return v == null ? 0L : v.longValue(); }

	private static Map<String, Object> mapOf(Object... kv) {
		Map<String, Object> m = new LinkedHashMap<>();
		for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
		return m;
	}
}
