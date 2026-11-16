package com.fenglin.springboottest.controller;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fenglin.springboottest.common.QueryUtil;
import com.fenglin.springboottest.common.Result;
import com.fenglin.springboottest.entity.AppItem;
import com.fenglin.springboottest.entity.Category;
import com.fenglin.springboottest.entity.Poem;
import com.fenglin.springboottest.entity.User;
import com.fenglin.springboottest.mapper.AppItemMapper;
import com.fenglin.springboottest.mapper.AppStatMapper;
import com.fenglin.springboottest.mapper.CategoryMapper;
import com.fenglin.springboottest.mapper.PoemMapper;
import com.fenglin.springboottest.mapper.UserMapper;
import com.fenglin.springboottest.service.AuthService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 后台管理接口（对首页「江湖拾遗 / 藏品」app_item 与分类 app_category 做增删改查）
 * 鉴权：所有接口均需在请求头携带 {@code Authorization: Bearer <token>}，
 * token 由 /api/auth/login 签发；无效或缺失返回 { success:false, message:"未登录或登录已失效…" }
 *
 * 约定（与前端 src/api/admin.js 一致）：
 *   GET    /api/admin/items?page=&pageSize=&keyword= -> { success, data:{ items, total, page, pageSize } }
 *   GET    /api/admin/items/{id}                     -> { success, data: AppItem }
 *   POST   /api/admin/items                          -> { success, data: AppItem(含新 id) }
 *   PUT    /api/admin/items/{id}                     -> { success, data: AppItem }
 *   DELETE /api/admin/items/{id}                     -> { success, message }
 *   GET    /api/admin/categories                     -> { success, data: [Category] }
 *   POST   /api/admin/categories                     -> { success, data: Category }
 *   PUT    /api/admin/categories/{id}                -> { success, data: Category }
 *   DELETE /api/admin/categories/{id}                -> { success, message }
 *
 * 扩展模块（概览看板 / 诗笺 / 用户 / 导出）：
 *   GET    /api/admin/dashboard                      -> 概览看板（统计卡 + 分类分布 + 近7日留句趋势）
 *   GET    /api/admin/poems?page=&pageSize=&keyword= -> 访客留句分页
 *   POST   /api/admin/poems                          -> 后台补录一句
 *   PUT    /api/admin/poems/{id}                     -> 修改留句
 *   DELETE /api/admin/poems/{id}                     -> 删除留句
 *   GET    /api/admin/users?page=&pageSize=&keyword= -> 前台用户分页（不含密码）
 *   PUT    /api/admin/users/{id}/role                -> 调整用户角色
 *   DELETE /api/admin/users/{id}                     -> 删除用户
 *   GET    /api/admin/export/{type}                  -> 导出 CSV（items / categories / poems / users）
 */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

	@Autowired
	private AppItemMapper itemMapper;

	@Autowired
	private CategoryMapper categoryMapper;

	@Autowired
	private PoemMapper poemMapper;

	@Autowired
	private UserMapper userMapper;

	@Autowired
	private AppStatMapper statMapper;

	@Autowired
	private AuthService authService;

	/* ---------------- 鉴权辅助 ---------------- */

	private static final int AUTH_OK = 0;
	private static final int AUTH_NOLOGIN = 1;
	private static final int AUTH_FORBIDDEN = 2;

	/**
	 * 鉴权状态：从 Authorization: Bearer <token> 解析并校验
	 *   - token 无效 / 缺失           -> AUTH_NOLOGIN
	 *   - token 有效但非后台管理员角色  -> AUTH_FORBIDDEN
	 *   - 通过                          -> AUTH_OK
	 */
	private int authState(String authorization) {
		if (authorization == null || !authorization.startsWith("Bearer ")) {
			return AUTH_NOLOGIN;
		}
		String token = authorization.substring(7).trim();
		if (!authService.isTokenValid(token)) {
			return AUTH_NOLOGIN;
		}
		if (!authService.isAdmin(token)) {
			return AUTH_FORBIDDEN;
		}
		return AUTH_OK;
	}

	private Result denyLogin() {
		return Result.fail("未登录或登录已失效，请重新登录");
	}

	private Result denyForbidden() {
		return Result.fail("该账号无后台管理权限");
	}

	/** 当前登录管理员信息（供前端展示 / 登录后权限探测） */
	@GetMapping("/me")
	public Result me(@RequestHeader(value = "Authorization", required = false) String authorization) {
		if (authorization == null || !authorization.startsWith("Bearer ")) {
			return denyLogin();
		}
		String token = authorization.substring(7).trim();
		if (!authService.isTokenValid(token)) {
			return denyLogin();
		}
		Map<String, Object> data = new LinkedHashMap<>();
		data.put("account", authService.getAccount(token));
		data.put("role", authService.getRole(token));
		data.put("isAdmin", authService.isAdmin(token));
		return okData(data);
	}

	private Result okData(Object data) {
		Result r = Result.ok("ok");
		r.setData(data);
		return r;
	}

	/* ================= 内容条目（app_item） ================= */

	@GetMapping("/items")
	public Result listItems(
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@RequestParam(defaultValue = "1") Integer page,
			@RequestParam(defaultValue = "10") Integer pageSize,
			@RequestParam(defaultValue = "") String keyword) {
		int auth = authState(authorization);
		if (auth == AUTH_NOLOGIN) return denyLogin();
		if (auth == AUTH_FORBIDDEN) return denyForbidden();

		int pageNo = (page == null || page < 1) ? 1 : page;
		int size = QueryUtil.pageSize(pageSize, 10, 50);
		String kw = QueryUtil.keyword(keyword);

		LambdaQueryWrapper<AppItem> wrapper = new LambdaQueryWrapper<>();
		if (!kw.isEmpty()) {
			// 转义 % 和 _：否则一串通配符会让索引失效，等同全表扫描
			String safe = QueryUtil.escapeLike(kw);
			wrapper.and(w -> w.like(AppItem::getTitle, safe).or().like(AppItem::getSummary, safe));
		}
		wrapper.orderByAsc(AppItem::getSortOrder).orderByAsc(AppItem::getId);

		Long total = itemMapper.selectCount(wrapper);
		int offset = QueryUtil.offset(pageNo, size);
		wrapper.last("LIMIT " + offset + ", " + size);
		List<AppItem> records = itemMapper.selectList(wrapper);

		Map<String, Object> data = new LinkedHashMap<>();
		data.put("items", records);
		data.put("total", total == null ? 0L : total);
		data.put("page", pageNo);
		data.put("pageSize", size);
		return okData(data);
	}

	@GetMapping("/items/{id}")
	public Result getItem(
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@PathVariable Long id) {
		int auth = authState(authorization);
		if (auth == AUTH_NOLOGIN) return denyLogin();
		if (auth == AUTH_FORBIDDEN) return denyForbidden();
		AppItem item = itemMapper.selectById(id);
		if (item == null) return Result.fail("条目不存在或已被雨打风吹去");
		return okData(item);
	}

	@PostMapping("/items")
	public Result createItem(
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@RequestBody AppItem body) {
		int auth = authState(authorization);
		if (auth == AUTH_NOLOGIN) return denyLogin();
		if (auth == AUTH_FORBIDDEN) return denyForbidden();
		if (body == null || body.getTitle() == null || body.getTitle().isBlank()) {
			return Result.fail("标题不能为空");
		}
		body.setId(null);
		body.setCreatedAt(null);
		body.setUpdatedAt(null);
		itemMapper.insert(body);
		return okData(body);
	}

	@PutMapping("/items/{id}")
	public Result updateItem(
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@PathVariable Long id,
			@RequestBody AppItem body) {
		int auth = authState(authorization);
		if (auth == AUTH_NOLOGIN) return denyLogin();
		if (auth == AUTH_FORBIDDEN) return denyForbidden();
		AppItem exist = itemMapper.selectById(id);
		if (exist == null) return Result.fail("条目不存在或已被雨打风吹去");
		if (body == null || body.getTitle() == null || body.getTitle().isBlank()) {
			return Result.fail("标题不能为空");
		}
		body.setId(id);
		body.setCreatedAt(null); // 不覆盖创建时间
		itemMapper.updateById(body);
		return okData(itemMapper.selectById(id));
	}

	@DeleteMapping("/items/{id}")
	public Result deleteItem(
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@PathVariable Long id) {
		int auth = authState(authorization);
		if (auth == AUTH_NOLOGIN) return denyLogin();
		if (auth == AUTH_FORBIDDEN) return denyForbidden();
		itemMapper.deleteById(id);
		return Result.ok("已删除该条目");
	}

	/* ================= 分类（app_category） ================= */

	@GetMapping("/categories")
	public Result listCategories(
			@RequestHeader(value = "Authorization", required = false) String authorization) {
		int auth = authState(authorization);
		if (auth == AUTH_NOLOGIN) return denyLogin();
		if (auth == AUTH_FORBIDDEN) return denyForbidden();
		List<Category> list = categoryMapper.selectList(
				new LambdaQueryWrapper<Category>()
						.orderByAsc(Category::getSortOrder)
						.orderByAsc(Category::getId));
		return okData(list);
	}

	@PostMapping("/categories")
	public Result createCategory(
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@RequestBody Category body) {
		int auth = authState(authorization);
		if (auth == AUTH_NOLOGIN) return denyLogin();
		if (auth == AUTH_FORBIDDEN) return denyForbidden();
		if (body == null || body.getName() == null || body.getName().isBlank()) {
			return Result.fail("分类名称不能为空");
		}
		if (body.getCode() == null || body.getCode().isBlank()) {
			return Result.fail("分类编码不能为空");
		}
		body.setId(null);
		body.setCreatedAt(null);
		body.setUpdatedAt(null);
		categoryMapper.insert(body);
		return okData(body);
	}

	@PutMapping("/categories/{id}")
	public Result updateCategory(
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@PathVariable Long id,
			@RequestBody Category body) {
		int auth = authState(authorization);
		if (auth == AUTH_NOLOGIN) return denyLogin();
		if (auth == AUTH_FORBIDDEN) return denyForbidden();
		Category exist = categoryMapper.selectById(id);
		if (exist == null) return Result.fail("分类不存在");
		if (body == null || body.getName() == null || body.getName().isBlank()) {
			return Result.fail("分类名称不能为空");
		}
		body.setId(id);
		body.setCreatedAt(null);
		categoryMapper.updateById(body);
		return okData(categoryMapper.selectById(id));
	}

	@DeleteMapping("/categories/{id}")
	public Result deleteCategory(
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@PathVariable Long id) {
		int auth = authState(authorization);
		if (auth == AUTH_NOLOGIN) return denyLogin();
		if (auth == AUTH_FORBIDDEN) return denyForbidden();
		categoryMapper.deleteById(id);
		return Result.ok("已删除该分类");
	}

	/* ================= 概览看板 ================= */

	private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
	private static final DateTimeFormatter DAY_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

	/**
	 * 概览看板：一次请求拿齐首页与后台需要的全部数字，避免前端为了几个数字拉全量列表。
	 *   stats  —— 藏品 / 分类 / 精选 / 热门 / 留句 / 用户 / 听雨人次
	 *   cats   —— 各分类下藏品数（柱状图）
	 *   trend  —— 近 7 日每日留句数（折线）
	 *   latest —— 最近 5 条留句（动态流）
	 */
	@GetMapping("/dashboard")
	public Result dashboard(
			@RequestHeader(value = "Authorization", required = false) String authorization) {
		int auth = authState(authorization);
		if (auth == AUTH_NOLOGIN) return denyLogin();
		if (auth == AUTH_FORBIDDEN) return denyForbidden();

		long itemTotal = nz(itemMapper.selectCount(null));
		long categoryTotal = nz(categoryMapper.selectCount(null));
		long featured = nz(itemMapper.selectCount(
				new LambdaQueryWrapper<AppItem>().eq(AppItem::getFeatured, 1)));
		long hot = nz(itemMapper.selectCount(
				new LambdaQueryWrapper<AppItem>().eq(AppItem::getHot, 1)));
		long poemTotal = nz(poemMapper.selectCount(null));
		long userTotal = nz(userMapper.selectCount(null));
		Long rain = statMapper.selectCnt("listen_rain");

		Map<String, Object> stats = new LinkedHashMap<>();
		stats.put("itemTotal", itemTotal);
		stats.put("categoryTotal", categoryTotal);
		stats.put("featured", featured);
		stats.put("hot", hot);
		stats.put("poemTotal", poemTotal);
		stats.put("userTotal", userTotal);
		stats.put("listenRain", rain == null ? 0L : rain);

		// 分类分布：全量取一次分类和藏品（本项目量级很小，够用且不依赖 GROUP BY）
		List<Category> cats = categoryMapper.selectList(
				new LambdaQueryWrapper<Category>()
						.orderByAsc(Category::getSortOrder).orderByAsc(Category::getId));
		List<AppItem> allItems = itemMapper.selectList(
				new LambdaQueryWrapper<AppItem>().select(AppItem::getId, AppItem::getCategoryId));
		Map<Long, Long> perCat = allItems.stream()
				.filter(i -> i.getCategoryId() != null)
				.collect(Collectors.groupingBy(AppItem::getCategoryId, Collectors.counting()));
		List<Map<String, Object>> catDist = new ArrayList<>();
		for (Category c : cats) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("id", c.getId());
			m.put("name", c.getName());
			m.put("count", perCat.getOrDefault(c.getId(), 0L));
			catDist.add(m);
		}

		// 近 7 日留句趋势：取近 7 天的数据在内存里归日，避免写原生 SQL
		LocalDate today = LocalDate.now();
		LocalDateTime from = today.minusDays(6).atStartOfDay();
		List<Poem> recent = poemMapper.selectList(
				new LambdaQueryWrapper<Poem>()
						.select(Poem::getId, Poem::getContent, Poem::getSource, Poem::getCreatedAt)
						.ge(Poem::getCreatedAt, from)
						.orderByDesc(Poem::getCreatedAt));
		Map<String, Long> byDay = recent.stream()
				.filter(p -> p.getCreatedAt() != null)
				.collect(Collectors.groupingBy(
						p -> p.getCreatedAt().toLocalDate().format(DAY_FMT), Collectors.counting()));
		List<Map<String, Object>> trend = new ArrayList<>();
		for (int i = 6; i >= 0; i--) {
			String day = today.minusDays(i).format(DAY_FMT);
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("day", day.substring(5)); // MM-dd 即可，前端直接展示
			m.put("count", byDay.getOrDefault(day, 0L));
			trend.add(m);
		}

		List<Map<String, Object>> latest = new ArrayList<>();
		recent.stream().limit(5).forEach(p -> {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("id", p.getId());
			m.put("content", p.getContent());
			m.put("source", p.getSource());
			m.put("createdAt", p.getCreatedAt() == null ? "" : p.getCreatedAt().format(FMT));
			latest.add(m);
		});

		Map<String, Object> data = new LinkedHashMap<>();
		data.put("stats", stats);
		data.put("cats", catDist);
		data.put("trend", trend);
		data.put("latest", latest);
		return okData(data);
	}

	/* ================= 众声诗笺（app_poem） ================= */

	@GetMapping("/poems")
	public Result listPoems(
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@RequestParam(defaultValue = "1") Integer page,
			@RequestParam(defaultValue = "10") Integer pageSize,
			@RequestParam(defaultValue = "") String keyword) {
		int auth = authState(authorization);
		if (auth == AUTH_NOLOGIN) return denyLogin();
		if (auth == AUTH_FORBIDDEN) return denyForbidden();

		int pageNo = (page == null || page < 1) ? 1 : page;
		int size = QueryUtil.pageSize(pageSize, 10, 50);
		String kw = QueryUtil.keyword(keyword);

		LambdaQueryWrapper<Poem> wrapper = new LambdaQueryWrapper<>();
		if (!kw.isEmpty()) {
			String safe = QueryUtil.escapeLike(kw);
			wrapper.and(w -> w.like(Poem::getContent, safe).or().like(Poem::getSource, safe));
		}
		wrapper.orderByDesc(Poem::getId);

		Long total = poemMapper.selectCount(wrapper);
		int offset = QueryUtil.offset(pageNo, size);
		wrapper.last("LIMIT " + offset + ", " + size);
		List<Poem> records = poemMapper.selectList(wrapper);

		// 提交者 IP 属于审计信息，不回给前端
		List<Map<String, Object>> rows = new ArrayList<>();
		for (Poem p : records) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("id", p.getId());
			m.put("content", p.getContent());
			m.put("source", p.getSource());
			m.put("createdAt", p.getCreatedAt() == null ? "" : p.getCreatedAt().format(FMT));
			rows.add(m);
		}

		Map<String, Object> data = new LinkedHashMap<>();
		data.put("items", rows);
		data.put("total", total == null ? 0L : total);
		data.put("page", pageNo);
		data.put("pageSize", size);
		return okData(data);
	}

	@PostMapping("/poems")
	public Result createPoem(
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@RequestBody Map<String, Object> body) {
		int auth = authState(authorization);
		if (auth == AUTH_NOLOGIN) return denyLogin();
		if (auth == AUTH_FORBIDDEN) return denyForbidden();

		String content = str(body, "content");
		String source = str(body, "source");
		if (content.isEmpty()) return Result.fail("诗句不能为空");
		if (content.length() < 2) return Result.fail("诗句至少 2 个字");
		if (content.length() > 200) return Result.fail("诗句请控制在 200 字以内");
		if (source.length() > 40) source = source.substring(0, 40);

		Long dup = poemMapper.selectCount(
				new LambdaQueryWrapper<Poem>().eq(Poem::getContent, content));
		if (nz(dup) > 0) return Result.fail("这句已被收录过了");

		Poem p = new Poem();
		p.setContent(content);
		p.setSource(source.isEmpty() ? null : source);
		p.setIp("admin");
		p.setCreatedAt(LocalDateTime.now());
		poemMapper.insert(p);
		return okData(p);
	}

	@PutMapping("/poems/{id}")
	public Result updatePoem(
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@PathVariable Long id,
			@RequestBody Map<String, Object> body) {
		int auth = authState(authorization);
		if (auth == AUTH_NOLOGIN) return denyLogin();
		if (auth == AUTH_FORBIDDEN) return denyForbidden();

		Poem exist = poemMapper.selectById(id);
		if (exist == null) return Result.fail("诗笺不存在或已被风带走");

		String content = str(body, "content");
		String source = str(body, "source");
		if (content.isEmpty()) return Result.fail("诗句不能为空");
		if (content.length() > 200) return Result.fail("诗句请控制在 200 字以内");
		if (source.length() > 40) source = source.substring(0, 40);

		Long dup = poemMapper.selectCount(
				new LambdaQueryWrapper<Poem>().eq(Poem::getContent, content).ne(Poem::getId, id));
		if (nz(dup) > 0) return Result.fail("这句已被收录过了");

		Poem update = new Poem();
		update.setId(id);
		update.setContent(content);
		update.setSource(source.isEmpty() ? null : source);
		poemMapper.updateById(update);
		return okData(poemMapper.selectById(id));
	}

	@DeleteMapping("/poems/{id}")
	public Result deletePoem(
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@PathVariable Long id) {
		int auth = authState(authorization);
		if (auth == AUTH_NOLOGIN) return denyLogin();
		if (auth == AUTH_FORBIDDEN) return denyForbidden();
		poemMapper.deleteById(id);
		return Result.ok("已抹去这页诗笺");
	}

	/* ================= 前台用户（app_user） ================= */

	@GetMapping("/users")
	public Result listUsers(
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@RequestParam(defaultValue = "1") Integer page,
			@RequestParam(defaultValue = "10") Integer pageSize,
			@RequestParam(defaultValue = "") String keyword) {
		int auth = authState(authorization);
		if (auth == AUTH_NOLOGIN) return denyLogin();
		if (auth == AUTH_FORBIDDEN) return denyForbidden();

		int pageNo = (page == null || page < 1) ? 1 : page;
		int size = QueryUtil.pageSize(pageSize, 10, 50);
		String kw = QueryUtil.keyword(keyword);

		LambdaQueryWrapper<User> wrapper = new LambdaQueryWrapper<>();
		if (!kw.isEmpty()) {
			String safe = QueryUtil.escapeLike(kw);
			wrapper.and(w -> w.like(User::getAccount, safe)
					.or().like(User::getNickname, safe)
					.or().like(User::getEmail, safe));
		}
		wrapper.orderByDesc(User::getId);

		Long total = userMapper.selectCount(wrapper);
		int offset = QueryUtil.offset(pageNo, size);
		wrapper.last("LIMIT " + offset + ", " + size);
		List<User> records = userMapper.selectList(wrapper);

		// 绝不把 password 哈希吐给前端：手动挑字段返回
		List<Map<String, Object>> rows = new ArrayList<>();
		for (User u : records) {
			Map<String, Object> m = new LinkedHashMap<>();
			m.put("id", u.getId());
			m.put("account", u.getAccount());
			m.put("nickname", u.getNickname());
			m.put("email", u.getEmail());
			m.put("phone", u.getPhone());
			m.put("role", u.getRole() == null || u.getRole().isEmpty() ? "user" : u.getRole());
			m.put("createdAt", u.getCreatedAt() == null ? "" : u.getCreatedAt().format(FMT));
			rows.add(m);
		}

		Map<String, Object> data = new LinkedHashMap<>();
		data.put("items", rows);
		data.put("total", total == null ? 0L : total);
		data.put("page", pageNo);
		data.put("pageSize", size);
		return okData(data);
	}

	@PutMapping("/users/{id}/role")
	public Result updateUserRole(
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@PathVariable Long id,
			@RequestBody Map<String, Object> body) {
		int auth = authState(authorization);
		if (auth == AUTH_NOLOGIN) return denyLogin();
		if (auth == AUTH_FORBIDDEN) return denyForbidden();

		String role = str(body, "role");
		if (!"user".equals(role) && !"admin".equals(role)) {
			return Result.fail("角色只能是 user 或 admin");
		}
		User exist = userMapper.selectById(id);
		if (exist == null) return Result.fail("用户不存在");

		User update = new User();
		update.setId(id);
		update.setRole(role);
		userMapper.updateById(update);

		Map<String, Object> data = new LinkedHashMap<>();
		data.put("id", id);
		data.put("role", role);
		return okData(data);
	}

	@DeleteMapping("/users/{id}")
	public Result deleteUser(
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@PathVariable Long id) {
		int auth = authState(authorization);
		if (auth == AUTH_NOLOGIN) return denyLogin();
		if (auth == AUTH_FORBIDDEN) return denyForbidden();
		userMapper.deleteById(id);
		return Result.ok("已将该用户请出阁外");
	}

	/* ================= 导出 ================= */

	/**
	 * 导出 CSV（Excel 可直接打开）。
	 * 带 BOM 头，避免 Excel 打开中文乱码；字段统一做 CSV 转义（引号、逗号、换行）。
	 */
	@GetMapping("/export/{type}")
	public ResponseEntity<byte[]> export(
			@RequestHeader(value = "Authorization", required = false) String authorization,
			@PathVariable String type) {
		if (authState(authorization) != AUTH_OK) {
			return ResponseEntity.status(401).build();
		}

		List<String> head = new ArrayList<>();
		List<List<String>> rows = new ArrayList<>();
		String file;

		switch (type) {
			case "items" -> {
				file = "藏品";
				head.addAll(List.of("ID", "标题", "分类", "简介", "精选", "热门", "排序", "创建时间"));
				Map<Long, String> catName = new LinkedHashMap<>();
				categoryMapper.selectList(null).forEach(c -> catName.put(c.getId(), c.getName()));
				for (AppItem i : itemMapper.selectList(
						new LambdaQueryWrapper<AppItem>()
								.orderByAsc(AppItem::getSortOrder).orderByAsc(AppItem::getId))) {
					rows.add(List.of(
							String.valueOf(i.getId()),
							s(i.getTitle()),
							catName.getOrDefault(i.getCategoryId(), "—"),
							s(i.getSummary()),
							i.getFeatured() != null && i.getFeatured() == 1 ? "是" : "否",
							i.getHot() != null && i.getHot() == 1 ? "是" : "否",
							String.valueOf(i.getSortOrder() == null ? 0 : i.getSortOrder()),
							i.getCreatedAt() == null ? "" : i.getCreatedAt().format(FMT)));
				}
			}
			case "categories" -> {
				file = "分类";
				head.addAll(List.of("ID", "编码", "名称", "父级ID", "排序", "创建时间"));
				for (Category c : categoryMapper.selectList(
						new LambdaQueryWrapper<Category>()
								.orderByAsc(Category::getSortOrder).orderByAsc(Category::getId))) {
					rows.add(List.of(
							String.valueOf(c.getId()),
							s(c.getCode()),
							s(c.getName()),
							String.valueOf(c.getParentId() == null ? 0 : c.getParentId()),
							String.valueOf(c.getSortOrder() == null ? 0 : c.getSortOrder()),
							c.getCreatedAt() == null ? "" : c.getCreatedAt().format(FMT)));
				}
			}
			case "poems" -> {
				file = "诗笺";
				head.addAll(List.of("ID", "诗句", "出处", "留句时间"));
				for (Poem p : poemMapper.selectList(
						new LambdaQueryWrapper<Poem>().orderByDesc(Poem::getId).last("LIMIT 5000"))) {
					rows.add(List.of(
							String.valueOf(p.getId()),
							s(p.getContent()),
							s(p.getSource()),
							p.getCreatedAt() == null ? "" : p.getCreatedAt().format(FMT)));
				}
			}
			case "users" -> {
				file = "用户";
				head.addAll(List.of("ID", "账号", "昵称", "邮箱", "手机", "角色", "注册时间"));
				for (User u : userMapper.selectList(
						new LambdaQueryWrapper<User>().orderByDesc(User::getId).last("LIMIT 5000"))) {
					rows.add(List.of(
							String.valueOf(u.getId()),
							s(u.getAccount()),
							s(u.getNickname()),
							s(u.getEmail()),
							s(u.getPhone()),
							"admin".equals(u.getRole()) ? "管理员" : "普通用户",
							u.getCreatedAt() == null ? "" : u.getCreatedAt().format(FMT)));
				}
			}
			default -> {
				return ResponseEntity.badRequest().build();
			}
		}

		StringBuilder sb = new StringBuilder("\uFEFF");
		sb.append(String.join(",", head.stream().map(this::csvCell).toList())).append("\r\n");
		for (List<String> r : rows) {
			sb.append(String.join(",", r.stream().map(this::csvCell).toList())).append("\r\n");
		}

		String filename = file + "-" + LocalDate.now().format(DAY_FMT) + ".csv";
		return ResponseEntity.ok()
				.header(HttpHeaders.CONTENT_TYPE, "text/csv; charset=UTF-8")
				.header(HttpHeaders.CONTENT_DISPOSITION,
						"attachment; filename=\"export.csv\"; filename*=UTF-8''"
								+ URLEncoder.encode(filename, StandardCharsets.UTF_8))
				.body(sb.toString().getBytes(StandardCharsets.UTF_8));
	}

	/* ---------------- 小工具 ---------------- */

	private long nz(Long v) {
		return v == null ? 0L : v;
	}

	/** 字符串兜底：null -> 空串（用于 CSV 导出） */
	private String s(String v) {
		return v == null ? "" : v;
	}

	private String str(Map<String, Object> body, String key) {
		if (body == null) return "";
		Object v = body.get(key);
		return v == null ? "" : String.valueOf(v).trim();
	}

	/** CSV 单元格转义：含逗号 / 引号 / 换行时整体加引号，内部引号翻倍 */
	private String csvCell(String raw) {
		String s = raw == null ? "" : raw;
		if (s.indexOf(',') >= 0 || s.indexOf('"') >= 0 || s.indexOf('\n') >= 0 || s.indexOf('\r') >= 0) {
			return "\"" + s.replace("\"", "\"\"") + "\"";
		}
		return s;
	}
}
