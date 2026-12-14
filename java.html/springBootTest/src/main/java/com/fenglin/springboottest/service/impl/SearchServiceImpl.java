package com.fenglin.springboottest.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fenglin.springboottest.common.PinyinUtil;
import com.fenglin.springboottest.common.QueryUtil;
import com.fenglin.springboottest.common.Result;
import com.fenglin.springboottest.entity.AppItem;
import com.fenglin.springboottest.entity.Category;
import com.fenglin.springboottest.mapper.AppItemMapper;
import com.fenglin.springboottest.mapper.CategoryMapper;
import com.fenglin.springboottest.service.SearchService;
import com.fenglin.springboottest.vo.CategoryVO;
import com.fenglin.springboottest.vo.ItemDetailVO;
import com.fenglin.springboottest.vo.ItemVO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 首页搜索 / 展示实现
 * 分级分类搜索：分类表 parent_id 构成树，传入父级编码时把其全部子孙分类
 * 一并纳入查询（如 jianghu 会命中「江湖动态」「门派名录」及其下所有条目）。
 */
@Service
public class SearchServiceImpl implements SearchService {

	@Autowired
	private CategoryMapper categoryMapper;

	@Autowired
	private AppItemMapper itemMapper;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	/** 搜索词计数：落库 app_search_hot，后端重启不清零（旧版为内存态） */

	@Override
	public Result search(String q, String category, Integer page, Integer pageSize) {
		String kw = QueryUtil.keyword(q);
		String cat = category == null ? "" : category.trim();
		int pageNo = page == null || page < 1 ? 1 : page;
		int size = QueryUtil.pageSize(pageSize, 20, 50);

		List<Category> allCategories = categoryMapper.selectList(null);
		Map<Long, String> codeById = new HashMap<>();
		for (Category c : allCategories) {
			codeById.put(c.getId(), c.getCode());
		}

		// 解析分类：all/空 = 不限；否则该分类及其全部子孙
		Set<Long> categoryIds = resolveCategoryIds(allCategories, cat);
		if (categoryIds != null && categoryIds.isEmpty()) {
			// 编码不存在：返回空结果而不是全部（避免误报）
			Result r = Result.ok("ok");
			r.setData(mapOf("items", Collections.emptyList(), "total", 0L));
			return r;
		}

		// 记录热搜词（空词不计；大小写归一，落库持久化）
		if (!kw.isEmpty()) {
			recordHot(kw.toLowerCase());
		}

		boolean pinyinMode = PinyinUtil.isPinyinQuery(kw);
		List<AppItem> records;
		long total;

		if (pinyinMode) {
			// 拼音查询：SQL LIKE 做不到，取分类下全部候选后在内存按「首字母 / 全拼」过滤。
			// 本项目藏品仅数十条，全量取出成本可忽略。
			String initials = PinyinUtil.initials(kw);
			String full = PinyinUtil.full(kw);
			// 纯辅音短串（如 yzs、jhhz）只能是首字母输入，不参与全拼匹配，避免宽松误命中
			boolean fullMode = full.length() >= 3 && full.matches(".*[aeiou].*");
			String fullNeedle = fullMode ? full : "";
			LambdaQueryWrapper<AppItem> base = new LambdaQueryWrapper<>();
			if (categoryIds != null) base.in(AppItem::getCategoryId, categoryIds);
			base.orderByAsc(AppItem::getSortOrder).orderByAsc(AppItem::getId);
			List<AppItem> candidates = itemMapper.selectList(base);
			// 标题命中优先于简介命中，同类再按命中位置靠前排序（稳定排序，同分保留原 sort_order）
			List<AppItem> matched = candidates.stream()
					.filter(i -> pinyinHit(i, initials, fullNeedle) >= 0)
					.sorted(Comparator.comparingInt(i -> pinyinHit(i, initials, fullNeedle)))
					.collect(Collectors.toList());
			total = matched.size();
			records = pageSlice(matched, pageNo, size);
		} else {
			// 中文/空查询：保持原 SQL LIKE + 手动分页，行为不变
			LambdaQueryWrapper<AppItem> wrapper = new LambdaQueryWrapper<>();
			if (categoryIds != null) {
				wrapper.in(AppItem::getCategoryId, categoryIds);
			}
			if (!kw.isEmpty()) {
				// 转义 % 和 _：否则一串通配符会让索引失效，等同全表扫描
				String safe = QueryUtil.escapeLike(kw);
				wrapper.and(w -> w.like(AppItem::getTitle, safe).or().like(AppItem::getSummary, safe));
			}
			wrapper.orderByAsc(AppItem::getSortOrder).orderByAsc(AppItem::getId);

			// 手动分页（count + LIMIT）：MP 3.5.9 分页插件已拆到独立依赖，此处不引入
			Long cnt = itemMapper.selectCount(wrapper);
			total = cnt == null ? 0L : cnt;
			int offset = QueryUtil.offset(pageNo, size);
			wrapper.last("LIMIT " + offset + ", " + size);
			records = itemMapper.selectList(wrapper);
		}

		List<ItemVO> items = records.stream()
				.map(i -> toItemVO(i, codeById))
				.collect(Collectors.toList());

		Result r = Result.ok("ok");
		r.setData(mapOf("items", items, "total", total));
		return r;
	}

	/**
	 * 拼音命中权重：标题命中返回命中位置(0..n)，仅简介命中返回 10000+位置，未命中返回 -1。
	 * 首字母与全拼两路取较靠前的位置，保证全拼输入（如 youzhisan）与首字母输入（如 yzs）都能命中。
	 */
	private static int pinyinHit(AppItem i, String initials, String fullNeedle) {
		String title = i.getTitle() == null ? "" : i.getTitle();
		String summary = i.getSummary() == null ? "" : i.getSummary();
		int t = Math.min(hitAt(PinyinUtil.initials(title), initials), hitAt(PinyinUtil.full(title), fullNeedle));
		if (t < Integer.MAX_VALUE) return t;
		int s = Math.min(hitAt(PinyinUtil.initials(summary), initials), hitAt(PinyinUtil.full(summary), fullNeedle));
		return s < Integer.MAX_VALUE ? 10000 + s : -1;
	}

	private static int hitAt(String text, String needle) {
		if (needle.isEmpty()) return Integer.MAX_VALUE;
		int at = text.indexOf(needle);
		return at < 0 ? Integer.MAX_VALUE : at;
	}

	/** 内存分页切片（拼音结果用），offset 经 QueryUtil 防溢出 */
	private List<AppItem> pageSlice(List<AppItem> all, int pageNo, int size) {
		int offset = QueryUtil.offset(pageNo, size);
		if (offset >= all.size()) return Collections.emptyList();
		int end = Math.min(offset + size, all.size());
		return new ArrayList<>(all.subList(offset, end));
	}

	/** 热搜词计数落库：计数失败不影响搜索主流程（表缺失/DB 抖动时静默降级） */
	private void recordHot(String word) {
		String w = word.length() > 100 ? word.substring(0, 100) : word;
		try {
			jdbcTemplate.update("INSERT INTO app_search_hot (`word`, `cnt`) VALUES (?, 1) " +
					"ON DUPLICATE KEY UPDATE `cnt` = `cnt` + 1", w);
		} catch (Exception ignored) {
			// 演示级：热搜统计不可用时搜索仍正常
		}
	}

	/** 实时热搜榜：按持久化计数降序，取前 limit 个 */
	@Override
	public Result hotSearches(Integer limit) {
		int n = limit == null || limit < 1 ? 8 : Math.min(limit, 50);
		List<Map<String, Object>> hot = new ArrayList<>();
		try {
			for (Map<String, Object> row : jdbcTemplate.queryForList(
					"SELECT `word`, `cnt` FROM app_search_hot ORDER BY `cnt` DESC, `word` ASC LIMIT " + n)) {
				Map<String, Object> m = new LinkedHashMap<>();
				m.put("word", row.get("word"));
				m.put("count", row.get("cnt"));
				hot.add(m);
			}
		} catch (Exception ignored) {
			// 表尚未建立时返回空榜，前端已有静态兜底
		}
		Result r = Result.ok("ok");
		r.setData(mapOf("items", hot));
		return r;
	}

	@Override
	public Result home() {
		List<Category> allCategories = categoryMapper.selectList(
				new LambdaQueryWrapper<Category>()
						.orderByAsc(Category::getSortOrder)
						.orderByAsc(Category::getId));

		List<CategoryVO> categories = allCategories.stream()
				.map(c -> {
					CategoryVO vo = new CategoryVO();
					vo.setId(c.getId());
					vo.setParentId(c.getParentId());
					vo.setCode(c.getCode());
					vo.setName(c.getName());
					return vo;
				})
				.collect(Collectors.toList());

		Map<Long, String> codeById = new HashMap<>();
		for (Category c : allCategories) {
			codeById.put(c.getId(), c.getCode());
		}

		// 热门搜索词（hot=1，最多 8 个）
		List<AppItem> hotItems = itemMapper.selectList(
				new LambdaQueryWrapper<AppItem>()
						.eq(AppItem::getHot, 1)
						.orderByAsc(AppItem::getSortOrder)
						.last("LIMIT 8"));
		List<String> hotWords = hotItems.stream()
				.map(AppItem::getTitle)
				.collect(Collectors.toList());

		// 精选条目（featured=1，最多 10 个；含三张诗笺藏品）
		List<AppItem> featuredItems = itemMapper.selectList(
				new LambdaQueryWrapper<AppItem>()
						.eq(AppItem::getFeatured, 1)
						.orderByAsc(AppItem::getSortOrder)
						.last("LIMIT 10"));
		List<ItemVO> featured = featuredItems.stream()
				.map(i -> toItemVO(i, codeById))
				.collect(Collectors.toList());

		Result r = Result.ok("ok");
		r.setData(mapOf("categories", categories, "hotWords", hotWords, "featured", featured));
		return r;
	}

	/**
	 * 条目详情：正文 + 面包屑 + 同分类相关条目（最多 4 条）
	 */
	@Override
	public Result item(Long id) {
		if (id == null || id < 1) {
			Result r = Result.fail("条目不存在");
			return r;
		}
		AppItem item = itemMapper.selectById(id);
		if (item == null) {
			Result r = Result.fail("条目不存在或已被雨打风吹去");
			return r;
		}

		List<Category> allCategories = categoryMapper.selectList(null);
		Map<Long, String> codeById = new HashMap<>();
		Map<Long, String> nameById = new HashMap<>();
		Map<Long, Long> parentById = new HashMap<>();
		for (Category c : allCategories) {
			codeById.put(c.getId(), c.getCode());
			nameById.put(c.getId(), c.getName());
			parentById.put(c.getId(), c.getParentId());
		}

		ItemDetailVO vo = new ItemDetailVO();
		vo.setId(item.getId());
		vo.setCategory(codeById.get(item.getCategoryId()));
		vo.setCategoryName(nameById.get(item.getCategoryId()));
		Long parentId = parentById.get(item.getCategoryId());
		if (parentId != null && parentId != 0L) {
			vo.setParentCategory(codeById.get(parentId));
			vo.setParentCategoryName(nameById.get(parentId));
		}
		vo.setIc(item.getIcon());
		vo.setTitle(item.getTitle());
		vo.setDesc(item.getSummary());
		vo.setDetail(item.getDetail());
		vo.setHot(item.getHot());
		vo.setFeatured(item.getFeatured());

		// 同分类相关条目（排除自身，按排序取最多 4 条）
		List<AppItem> relatedItems = itemMapper.selectList(
				new LambdaQueryWrapper<AppItem>()
						.eq(AppItem::getCategoryId, item.getCategoryId())
						.ne(AppItem::getId, item.getId())
						.orderByAsc(AppItem::getSortOrder)
						.orderByAsc(AppItem::getId)
						.last("LIMIT 4"));
		vo.setRelated(relatedItems.stream()
				.map(i -> toItemVO(i, codeById))
				.collect(Collectors.toList()));

		Result r = Result.ok("ok");
		r.setData(vo);
		return r;
	}

	/**
	 * 解析分类编码 -> 该分类及其全部子孙的 ID 集合
	 *
	 * @return null 表示不过滤（all / 空编码）；空集合表示编码不存在
	 */
	private Set<Long> resolveCategoryIds(List<Category> all, String code) {
		if (code.isEmpty() || "all".equalsIgnoreCase(code)) {
			return null;
		}

		Category target = null;
		for (Category c : all) {
			if (code.equalsIgnoreCase(c.getCode())) {
				target = c;
				break;
			}
		}
		if (target == null) {
			return Collections.emptySet();
		}

		// 子孙索引：parentId -> children
		Map<Long, List<Category>> childrenByParent = new HashMap<>();
		for (Category c : all) {
			childrenByParent.computeIfAbsent(c.getParentId(), k -> new ArrayList<>()).add(c);
		}

		// 自顶向下收集
		Set<Long> ids = new HashSet<>();
		Deque<Category> stack = new ArrayDeque<>();
		stack.push(target);
		while (!stack.isEmpty()) {
			Category cur = stack.pop();
			if (!ids.add(cur.getId())) {
				continue;
			}
			List<Category> children = childrenByParent.get(cur.getId());
			if (children != null) {
				children.forEach(stack::push);
			}
		}
		return ids;
	}

	private ItemVO toItemVO(AppItem item, Map<Long, String> codeById) {
		ItemVO vo = new ItemVO();
		vo.setId(item.getId());
		vo.setCategory(codeById.get(item.getCategoryId()));
		vo.setIc(item.getIcon());
		vo.setTitle(item.getTitle());
		vo.setDesc(item.getSummary());
		return vo;
	}

	private static Map<String, Object> mapOf(Object... kv) {
		Map<String, Object> m = new LinkedHashMap<>();
		for (int i = 0; i + 1 < kv.length; i += 2) {
			m.put(String.valueOf(kv[i]), kv[i + 1]);
		}
		return m;
	}
}
