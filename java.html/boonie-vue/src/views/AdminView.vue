<script setup>
/**
 * 后台管理主界面 · 离恨烟 烟雨阁
 *
 * 侧边栏（概览 / 藏品 / 分类 / 诗笺 / 用户）+ 右侧主区。
 *   概览  —— 数据看板：统计卡 + 分类分布柱状图 + 近 7 日留句趋势 + 最新诗笺
 *   藏品  —— app_item 增删改查（列表 / 搜索 / 分页 / 弹窗表单）
 *   分类  —— app_category 增删改查
 *   诗笺  —— app_poem 访客留句审阅：分页 / 搜索 / 补录 / 修改 / 删除
 *   用户  —— app_user 前台用户：分页 / 搜索 / 调整角色 / 删除
 * 另外：顶栏可按当前模块导出 CSV。
 * 所有接口经 src/api/admin.js 自动携带 Bearer token；令牌失效自动退回登录页。
 */
import { ref, reactive, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'

import { useUserStore } from '@/stores/user'
import {
  fetchItems,
  createItem,
  updateItem,
  removeItem,
  fetchCategories,
  createCategory,
  updateCategory,
  removeCategory,
  fetchProfile,
  fetchDashboard,
  fetchPoems,
  createPoem,
  updatePoem,
  removePoem,
  fetchUsers,
  updateUserRole,
  removeUser,
  exportCsv,
} from '@/api/admin'

const router = useRouter()
const user = useUserStore()

/* ---------------- 侧边栏 / 菜单 ---------------- */
const activeMenu = ref('overview')

/**
 * 菜单表：分组（运营 / 内容 / 人）+ 图标 + 名称。
 * 用配置驱动，新增模块只要往这里加一项，再补一段面板即可。
 */
const menuGroups = [
  {
    label: '总览',
    items: [{ key: 'overview', icon: '❖', text: '数据看板' }],
  },
  {
    label: '内容',
    items: [
      { key: 'items', icon: '❀', text: '藏品管理' },
      { key: 'categories', icon: '▤', text: '分类管理' },
      { key: 'poems', icon: '✎', text: '诗笺管理' },
    ],
  },
  {
    label: '人事',
    items: [{ key: 'users', icon: '☯', text: '用户管理' }],
  },
]

const flatMenu = menuGroups.reduce((all, g) => all.concat(g.items), [])
const titleMap = flatMenu.reduce((m, it) => ((m[it.key] = it.text), m), {})
const menuDesc = {
  overview: '一屏掌握烟雨阁的全部动静',
  items: '首页「江湖拾遗 / 阁中珍藏」的内容来源',
  categories: '藏品归档的骨架，决定前台导航',
  poems: '访客留在烟雨簿上的句子，可审可删',
  users: '前台注册用户与角色权限',
}

/** 各模块对应的导出类型（导出按钮用） */
const exportType = { items: 'items', categories: 'categories', poems: 'poems', users: 'users' }
const canExport = computed(() => !!exportType[activeMenu.value])

const accountDisplay = computed(() => user.account || '阁主')
const roleDisplay = ref('')
const exporting = ref(false)

function backHome() {
  router.push({ path: '/' })
}
async function onLogout() {
  await user.logout()
  router.push({ name: 'admin-login' })
}

/** 无后台权限：提示后退回登录页 */
function handleForbidden() {
  notify('该账号无后台管理权限，请重新登录', 'err')
  user.logout()
  setTimeout(() => router.push({ name: 'admin-login' }), 600)
}

/* ---------------- 轻量提示 ---------------- */
const toast = reactive({ show: false, msg: '', type: '' })
let toastTimer = null
function notify(msg, type = 'ok') {
  toast.msg = msg
  toast.type = type
  toast.show = true
  clearTimeout(toastTimer)
  toastTimer = setTimeout(() => (toast.show = false), 2600)
}

/** 令牌失效统一处理 */
function handleAuthFail() {
  notify('登录已失效，请重新登录', 'err')
  user.logout()
  setTimeout(() => router.push({ name: 'admin-login' }), 600)
}

/** 统一错误处理：401 / 403 分流，其余弹提示。返回 true 表示已处理 */
function guard(res, fallback = '操作失败') {
  if (res && res.success) return false
  if (res && res.code === 401) {
    handleAuthFail()
    return true
  }
  if (res && res.code === 403) {
    handleForbidden()
    return true
  }
  notify((res && res.message) || fallback, 'err')
  return true
}

/* ---------------- 分类（供下拉 / 映射使用） ---------------- */
const categories = ref([])
const categoryMap = computed(() => {
  const m = {}
  categories.value.forEach((c) => (m[c.id] = c))
  return m
})
const categoryName = (id) => (categoryMap.value[id] ? categoryMap.value[id].name : '—')

async function loadCategories() {
  const res = await fetchCategories()
  if (guard(res, '分类加载失败')) return
  categories.value = res.data || []
}

/* ---------------- 概览数据看板 ---------------- */
const dash = reactive({
  loading: false,
  stats: { itemTotal: 0, categoryTotal: 0, featured: 0, hot: 0, poemTotal: 0, userTotal: 0, listenRain: 0 },
  cats: [],
  trend: [],
  latest: [],
})

async function loadDashboard() {
  dash.loading = true
  const res = await fetchDashboard()
  dash.loading = false
  if (guard(res, '看板数据加载失败')) return
  const d = res.data || {}
  Object.assign(dash.stats, d.stats || {})
  dash.cats = d.cats || []
  dash.trend = d.trend || []
  dash.latest = d.latest || []
}

/** 统计卡配置（数字 + 说明 + 装饰符号） */
const statCards = computed(() => [
  { num: dash.stats.itemTotal, lab: '藏品总数', sub: '首页可检索', sign: '❀' },
  { num: dash.stats.categoryTotal, lab: '分类总数', sub: '含子分类', sign: '▤' },
  { num: dash.stats.featured, lab: '首页精选', sub: '珍藏卷轴', sign: '✦' },
  { num: dash.stats.hot, lab: '热门词条', sub: '热度标记', sign: '🔥' },
  { num: dash.stats.poemTotal, lab: '诗笺留句', sub: '众声所寄', sign: '✎' },
  { num: dash.stats.userTotal, lab: '注册用户', sub: '前台账号', sign: '☯' },
  { num: dash.stats.listenRain, lab: '听雨人次', sub: '伞下听雨', sign: '☂' },
])

/** 分类分布柱状图：取最大值做百分比高度（最少 1 条也看得见） */
const catMax = computed(() => {
  const m = Math.max(...dash.cats.map((c) => c.count || 0), 1)
  return m
})
const catBarH = (n) => {
  if (!n) return 2
  return Math.max(4, Math.round((n / catMax.value) * 100))
}

/** 近 7 日趋势：用一个 SVG 折线 + 面积，避免引入图表库 */
const trendMax = computed(() => Math.max(...dash.trend.map((t) => t.count || 0), 1))

const trendPoints = computed(() => {
  const arr = dash.trend
  if (!arr.length) return ''
  const W = 300
  const H = 90
  const stepX = arr.length > 1 ? W / (arr.length - 1) : W
  return arr
    .map((t, i) => {
      const x = i * stepX
      const y = H - ((t.count || 0) / trendMax.value) * (H - 12) - 6
      return `${x.toFixed(1)},${y.toFixed(1)}`
    })
    .join(' ')
})

/** 面积填充路径（折线下方到基线闭合） */
const trendArea = computed(() => {
  const pts = trendPoints.value
  if (!pts) return ''
  return `M0,90 L${pts.split(' ').join(' L')} L300,90 Z`
})

/** 折线图上的点坐标，用于画圆点 */
const trendDots = computed(() => {
  const arr = dash.trend
  if (!arr.length) return []
  const W = 300
  const H = 90
  const stepX = arr.length > 1 ? W / (arr.length - 1) : W
  return arr.map((t, i) => ({
    x: i * stepX,
    y: H - ((t.count || 0) / trendMax.value) * (H - 12) - 6,
    count: t.count || 0,
    day: t.day,
  }))
})

/* ---------------- 藏品（app_item）管理 ---------------- */
const items = ref([])
const itemTotal = ref(0)
const itemPage = ref(1)
const itemPageSize = ref(8)
const itemKeyword = ref('')
const itemLoading = ref(false)
/** 精选 / 热门快捷筛选：all | featured | hot */
const itemFilter = ref('all')

async function loadItems() {
  itemLoading.value = true
  const res = await fetchItems({
    page: itemPage.value,
    pageSize: itemPageSize.value,
    keyword: itemKeyword.value,
  })
  itemLoading.value = false
  if (guard(res, '藏品加载失败')) return
  items.value = res.data.items || []
  itemTotal.value = res.data.total || 0
}

/** 按快捷筛选过滤当前页（纯前端过滤，避免后端再加参数） */
const shownItems = computed(() => {
  if (itemFilter.value === 'featured') return items.value.filter((i) => i.featured === 1)
  if (itemFilter.value === 'hot') return items.value.filter((i) => i.hot === 1)
  return items.value
})

function searchItems() {
  itemPage.value = 1
  loadItems()
}
function changeItemPage(p) {
  itemPage.value = p
  loadItems()
}
function setItemFilter(f) {
  itemFilter.value = f
}

/* 藏品弹窗表单 */
const itemModal = reactive({ show: false, editing: false, saving: false, form: blankItem() })
function blankItem() {
  return {
    id: null,
    icon: '🪶',
    title: '',
    categoryId: '',
    summary: '',
    detail: '',
    hot: false,
    featured: false,
    sortOrder: 0,
  }
}
function openItemCreate() {
  Object.assign(itemModal, { show: true, editing: false, saving: false, form: blankItem() })
  if (categories.value.length) itemModal.form.categoryId = categories.value[0].id
}
function openItemEdit(row) {
  Object.assign(itemModal, {
    show: true,
    editing: true,
    saving: false,
    form: {
      id: row.id,
      icon: row.icon || '🪶',
      title: row.title || '',
      categoryId: row.categoryId ?? '',
      summary: row.summary || '',
      detail: row.detail || '',
      hot: row.hot === 1,
      featured: row.featured === 1,
      sortOrder: row.sortOrder ?? 0,
    },
  })
}
async function saveItem() {
  if (!itemModal.form.title.trim()) {
    notify('标题不能为空', 'err')
    return
  }
  itemModal.saving = true
  const f = itemModal.form
  const payload = {
    icon: f.icon || '🪶',
    title: f.title.trim(),
    categoryId: f.categoryId === '' || f.categoryId == null ? null : Number(f.categoryId),
    summary: f.summary,
    detail: f.detail,
    hot: f.hot ? 1 : 0,
    featured: f.featured ? 1 : 0,
    sortOrder: Number(f.sortOrder) || 0,
  }
  const res = itemModal.editing ? await updateItem(f.id, payload) : await createItem(payload)
  itemModal.saving = false
  if (guard(res, '保存失败')) return
  notify(itemModal.editing ? '已更新藏品' : '已新增藏品', 'ok')
  itemModal.show = false
  loadItems()
  loadDashboard()
}

/** 一键切换精选 / 热门（列表内直接点，比进弹窗快得多） */
async function toggleItemFlag(row, field) {
  const payload = {
    icon: row.icon,
    title: row.title,
    categoryId: row.categoryId,
    summary: row.summary,
    detail: row.detail,
    hot: field === 'hot' ? (row.hot === 1 ? 0 : 1) : row.hot,
    featured: field === 'featured' ? (row.featured === 1 ? 0 : 1) : row.featured,
    sortOrder: row.sortOrder ?? 0,
  }
  const res = await updateItem(row.id, payload)
  if (guard(res, '更新失败')) return
  row[field] = payload[field]
  notify(field === 'featured' ? '已切换首页精选' : '已切换热门标记', 'ok')
  loadDashboard()
}

/* 删除确认 */
const pendingItem = ref(null)
function askDeleteItem(row) {
  pendingItem.value = row
}
async function confirmDeleteItem() {
  if (!pendingItem.value) return
  const res = await removeItem(pendingItem.value.id)
  pendingItem.value = null
  if (guard(res, '删除失败')) return
  notify('已删除该藏品', 'ok')
  loadItems()
  loadDashboard()
}

/* ---------------- 分类（app_category）管理 ---------------- */
const catRows = ref([])
const catLoading = ref(false)
async function loadCategoriesTable() {
  catLoading.value = true
  const res = await fetchCategories()
  catLoading.value = false
  if (guard(res, '分类加载失败')) return
  catRows.value = res.data || []
}

/** 各分类下的藏品数（从 dashboard 里取，用于提示删除风险） */
const catCountMap = computed(() => {
  const m = {}
  dash.cats.forEach((c) => (m[c.id] = c.count))
  return m
})

const catModal = reactive({ show: false, editing: false, saving: false, form: blankCat() })
function blankCat() {
  return { id: null, code: '', name: '', parentId: 0, sortOrder: 0 }
}
function openCatCreate() {
  Object.assign(catModal, { show: true, editing: false, saving: false, form: blankCat() })
}
function openCatEdit(row) {
  Object.assign(catModal, {
    show: true,
    editing: true,
    saving: false,
    form: {
      id: row.id,
      code: row.code || '',
      name: row.name || '',
      parentId: row.parentId ?? 0,
      sortOrder: row.sortOrder ?? 0,
    },
  })
}
async function saveCat() {
  if (!catModal.form.name.trim()) {
    notify('分类名称不能为空', 'err')
    return
  }
  if (!catModal.form.code.trim()) {
    notify('分类编码不能为空', 'err')
    return
  }
  catModal.saving = true
  const f = catModal.form
  const payload = {
    code: f.code.trim(),
    name: f.name.trim(),
    parentId: Number(f.parentId) || 0,
    sortOrder: Number(f.sortOrder) || 0,
  }
  const res = catModal.editing ? await updateCategory(f.id, payload) : await createCategory(payload)
  catModal.saving = false
  if (guard(res, '保存失败')) return
  notify(catModal.editing ? '已更新分类' : '已新增分类', 'ok')
  catModal.show = false
  loadCategoriesTable()
  loadCategories()
  loadDashboard()
}

const pendingCat = ref(null)
function askDeleteCat(row) {
  pendingCat.value = row
}
async function confirmDeleteCat() {
  if (!pendingCat.value) return
  const res = await removeCategory(pendingCat.value.id)
  pendingCat.value = null
  if (guard(res, '删除失败')) return
  notify('已删除该分类', 'ok')
  loadCategoriesTable()
  loadCategories()
  loadDashboard()
}

/* ---------------- 诗笺（app_poem）管理 ---------------- */
const poems = ref([])
const poemTotal = ref(0)
const poemPage = ref(1)
const poemPageSize = ref(10)
const poemKeyword = ref('')
const poemLoading = ref(false)

async function loadPoems() {
  poemLoading.value = true
  const res = await fetchPoems({
    page: poemPage.value,
    pageSize: poemPageSize.value,
    keyword: poemKeyword.value,
  })
  poemLoading.value = false
  if (guard(res, '诗笺加载失败')) return
  poems.value = res.data.items || []
  poemTotal.value = res.data.total || 0
}
function searchPoems() {
  poemPage.value = 1
  loadPoems()
}
function changePoemPage(p) {
  poemPage.value = p
  loadPoems()
}

const poemModal = reactive({ show: false, editing: false, saving: false, form: { id: null, content: '', source: '' } })
function openPoemCreate() {
  Object.assign(poemModal, { show: true, editing: false, saving: false, form: { id: null, content: '', source: '' } })
}
function openPoemEdit(row) {
  Object.assign(poemModal, {
    show: true,
    editing: true,
    saving: false,
    form: { id: row.id, content: row.content || '', source: row.source || '' },
  })
}
async function savePoem() {
  const f = poemModal.form
  if (!f.content.trim()) {
    notify('诗句不能为空', 'err')
    return
  }
  poemModal.saving = true
  const payload = { content: f.content.trim(), source: f.source.trim() }
  const res = poemModal.editing ? await updatePoem(f.id, payload) : await createPoem(payload)
  poemModal.saving = false
  if (guard(res, '保存失败')) return
  notify(poemModal.editing ? '已改定这页诗笺' : '已收录这页诗笺', 'ok')
  poemModal.show = false
  loadPoems()
  loadDashboard()
}

const pendingPoem = ref(null)
function askDeletePoem(row) {
  pendingPoem.value = row
}
async function confirmDeletePoem() {
  if (!pendingPoem.value) return
  const res = await removePoem(pendingPoem.value.id)
  pendingPoem.value = null
  if (guard(res, '删除失败')) return
  notify('已抹去这页诗笺', 'ok')
  loadPoems()
  loadDashboard()
}

/* ---------------- 用户（app_user）管理 ---------------- */
const users = ref([])
const userTotal = ref(0)
const userPage = ref(1)
const userPageSize = ref(10)
const userKeyword = ref('')
const userLoading = ref(false)

async function loadUsers() {
  userLoading.value = true
  const res = await fetchUsers({
    page: userPage.value,
    pageSize: userPageSize.value,
    keyword: userKeyword.value,
  })
  userLoading.value = false
  if (guard(res, '用户加载失败')) return
  users.value = res.data.items || []
  userTotal.value = res.data.total || 0
}
function searchUsers() {
  userPage.value = 1
  loadUsers()
}
function changeUserPage(p) {
  userPage.value = p
  loadUsers()
}

/** 角色切换：user <-> admin，切换后立刻写库 */
async function toggleUserRole(row) {
  const next = row.role === 'admin' ? 'user' : 'admin'
  const res = await updateUserRole(row.id, next)
  if (guard(res, '角色调整失败')) return
  row.role = next
  notify(next === 'admin' ? '已升为管理员' : '已降为普通用户', 'ok')
  loadDashboard()
}

const pendingUser = ref(null)
function askDeleteUser(row) {
  pendingUser.value = row
}
async function confirmDeleteUser() {
  if (!pendingUser.value) return
  const res = await removeUser(pendingUser.value.id)
  pendingUser.value = null
  if (guard(res, '删除失败')) return
  notify('已将该用户请出阁外', 'ok')
  loadUsers()
  loadDashboard()
}

/* ---------------- 导出 ---------------- */
async function doExport() {
  const type = exportType[activeMenu.value]
  if (!type || exporting.value) return
  exporting.value = true
  const res = await exportCsv(type)
  exporting.value = false
  if (guard(res, '导出失败')) return
  notify(`已导出 ${res.filename}`, 'ok')
}

/* ---------------- 汇总重置 ---------------- */
/** 关闭所有确认弹窗（点击遮罩时用） */
function closeConfirm() {
  pendingItem.value = null
  pendingCat.value = null
  pendingPoem.value = null
  pendingUser.value = null
}

/* 切换菜单时按需加载 */
function switchMenu(menu) {
  activeMenu.value = menu
  if (menu === 'items') loadItems()
  else if (menu === 'categories') loadCategoriesTable()
  else if (menu === 'poems') loadPoems()
  else if (menu === 'users') loadUsers()
  else if (menu === 'overview') loadDashboard()
}

onMounted(() => {
  user.restore()
  fetchProfile()
    .then((p) => {
      if (p.success && p.data) roleDisplay.value = p.data.role || ''
    })
    .catch(() => {})
  loadCategories().then(() => {
    // 默认进入数据看板
    loadDashboard()
  })
})
</script>

<template>
  <div class="admin-shell">
    <!-- 侧边栏 -->
    <aside class="admin-sidebar">
      <div class="side-brand">
        <div class="seal-mark side-seal">阁</div>
        <div class="brand-text">
          <div class="side-title">烟雨阁</div>
          <div class="side-sub">江 湖 拾 遗 · 后 台</div>
        </div>
      </div>

      <nav class="side-menu">
        <template v-for="g in menuGroups" :key="g.label">
          <div class="menu-group">{{ g.label }}</div>
          <a
            v-for="it in g.items"
            :key="it.key"
            :class="{ active: activeMenu === it.key }"
            @click="switchMenu(it.key)"
          >
            <span class="mi">{{ it.icon }}</span>
            <span class="mt">{{ it.text }}</span>
            <span class="mglow"></span>
          </a>
        </template>
      </nav>

      <div class="side-foot">
        <div class="side-user">
          <span class="avatar">阁</span>
          <div class="uinfo">
            <div class="uname">{{ accountDisplay }}</div>
            <div class="urole">{{ roleDisplay === 'admin' ? '后台管理员' : (roleDisplay || '管理员') }}</div>
          </div>
        </div>
        <div class="side-actions">
          <a class="link" @click="backHome">返回前台</a>
          <a class="link logout" @click="onLogout">退出登录</a>
        </div>
      </div>
    </aside>

    <!-- 主区 -->
    <main class="admin-main">
      <header class="admin-topbar">
        <div class="tb-left">
          <h2>{{ titleMap[activeMenu] }}</h2>
          <p class="crumb">{{ menuDesc[activeMenu] }}</p>
        </div>
        <div class="tb-right">
          <button v-if="canExport" class="btn ghost sm tb-btn" :disabled="exporting" @click="doExport">
            {{ exporting ? '导出中…' : '导出 CSV' }}
          </button>
          <button class="btn ghost sm tb-btn" @click="switchMenu(activeMenu)">刷新</button>
        </div>
      </header>

      <div class="admin-content">
        <!-- ============ 概览 · 数据看板 ============ -->
        <section v-if="activeMenu === 'overview'" class="panel">
          <div class="stat-grid">
            <div v-for="c in statCards" :key="c.lab" class="stat-card">
              <span class="sign">{{ c.sign }}</span>
              <div class="num">{{ dash.loading ? '…' : c.num }}</div>
              <div class="lab">{{ c.lab }}</div>
              <div class="sub">{{ c.sub }}</div>
            </div>
          </div>

          <div class="board-grid">
            <!-- 分类分布 -->
            <div class="board-card">
              <div class="board-head">
                <h3>分类分布</h3>
                <span class="hint">各分类下藏品数量</span>
              </div>
              <div v-if="!dash.cats.length" class="empty small">暂无分类数据</div>
              <div v-else class="bars">
                <div v-for="c in dash.cats" :key="c.id" class="bar-col" :title="`${c.name}：${c.count} 件`">
                  <span class="bar-num">{{ c.count }}</span>
                  <div class="bar-track">
                    <div class="bar-fill" :style="{ height: catBarH(c.count) + '%' }"></div>
                  </div>
                  <span class="bar-name">{{ c.name }}</span>
                </div>
              </div>
            </div>

            <!-- 近 7 日留句趋势 -->
            <div class="board-card">
              <div class="board-head">
                <h3>近七日留句</h3>
                <span class="hint">访客在烟雨簿上的足迹</span>
              </div>
              <div class="trend-wrap">
                <svg class="trend" viewBox="0 0 300 96" preserveAspectRatio="none">
                  <defs>
                    <linearGradient id="trendFill" x1="0" y1="0" x2="0" y2="1">
                      <stop offset="0%" stop-color="#4e8d86" stop-opacity="0.32" />
                      <stop offset="100%" stop-color="#4e8d86" stop-opacity="0" />
                    </linearGradient>
                  </defs>
                  <line v-for="n in 3" :key="n" :x1="0" :x2="300" :y1="n * 24" :y2="n * 24" class="grid-line" />
                  <path v-if="trendArea" :d="trendArea" fill="url(#trendFill)" />
                  <polyline v-if="trendPoints" :points="trendPoints" class="trend-line" />
                  <circle v-for="(d, i) in trendDots" :key="i" :cx="d.x" :cy="d.y" r="2.6" class="trend-dot">
                    <title>{{ d.day }}：{{ d.count }} 句</title>
                  </circle>
                </svg>
                <div class="trend-x">
                  <span v-for="(t, i) in dash.trend" :key="i">{{ t.day }}</span>
                </div>
              </div>
            </div>

            <!-- 最新诗笺 -->
            <div class="board-card wide">
              <div class="board-head">
                <h3>最新诗笺</h3>
                <a class="hint link" @click="switchMenu('poems')">查看全部 →</a>
              </div>
              <div v-if="!dash.latest.length" class="empty small">还没有人留句</div>
              <ul v-else class="latest-list">
                <li v-for="p in dash.latest" :key="p.id">
                  <span class="lq">「{{ p.content }}」</span>
                  <span class="ls">{{ p.source || '佚名' }}</span>
                  <span class="lt">{{ p.createdAt }}</span>
                </li>
              </ul>
            </div>
          </div>

          <p class="panel-tip">
            提示：首页「江湖拾遗 / 阁中珍藏」展示的内容，均来自「藏品管理」；标记「首页精选」的藏品会出现在首页珍藏卷轴。
            诗笺来自前台访客留句，可在「诗笺管理」中审阅或删改。
          </p>
        </section>

        <!-- ============ 藏品管理 ============ -->
        <section v-else-if="activeMenu === 'items'" class="panel">
          <div class="toolbar">
            <div class="search">
              <input v-model="itemKeyword" class="input" placeholder="搜索标题 / 简介" @keyup.enter="searchItems" />
              <button class="btn ghost sm" @click="searchItems">搜索</button>
            </div>
            <div class="filter-tabs">
              <a :class="{ on: itemFilter === 'all' }" @click="setItemFilter('all')">全部</a>
              <a :class="{ on: itemFilter === 'featured' }" @click="setItemFilter('featured')">精选</a>
              <a :class="{ on: itemFilter === 'hot' }" @click="setItemFilter('hot')">热门</a>
            </div>
            <button class="btn primary sm" @click="openItemCreate">+ 新增藏品</button>
          </div>

          <div class="table-wrap">
            <table class="data-table">
              <thead>
                <tr>
                  <th style="width: 56px">图标</th>
                  <th>标题</th>
                  <th style="width: 110px">分类</th>
                  <th>简介</th>
                  <th style="width: 70px">精选</th>
                  <th style="width: 70px">热门</th>
                  <th style="width: 72px">排序</th>
                  <th style="width: 130px">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-if="itemLoading"><td colspan="8" class="empty">加载中…</td></tr>
                <tr v-else-if="!shownItems.length">
                  <td colspan="8" class="empty">
                    {{ itemFilter === 'all' ? '暂无藏品，点击「新增藏品」创建第一条' : '本页没有符合条件的藏品，可翻页或切换筛选' }}
                  </td>
                </tr>
                <tr v-for="row in shownItems" :key="row.id">
                  <td class="ic-cell">{{ row.icon || '🪶' }}</td>
                  <td class="title-cell">{{ row.title }}</td>
                  <td>{{ categoryName(row.categoryId) }}</td>
                  <td class="summary-cell">{{ row.summary || '—' }}</td>
                  <td>
                    <span
                      :class="['tag', 'clickable', row.featured === 1 ? 'on' : '']"
                      title="点击切换"
                      @click="toggleItemFlag(row, 'featured')"
                    >{{ row.featured === 1 ? '是' : '否' }}</span>
                  </td>
                  <td>
                    <span
                      :class="['tag', 'clickable', row.hot === 1 ? 'on' : '']"
                      title="点击切换"
                      @click="toggleItemFlag(row, 'hot')"
                    >{{ row.hot === 1 ? '是' : '否' }}</span>
                  </td>
                  <td>{{ row.sortOrder ?? 0 }}</td>
                  <td class="ops">
                    <a class="link" @click="openItemEdit(row)">编辑</a>
                    <a class="link danger" @click="askDeleteItem(row)">删除</a>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>

          <div class="pager" v-if="itemTotal > itemPageSize">
            <button class="pg" :disabled="itemPage <= 1" @click="changeItemPage(itemPage - 1)">上一页</button>
            <span class="pg-info">第 {{ itemPage }} 页 / 共 {{ Math.ceil(itemTotal / itemPageSize) }} 页 · {{ itemTotal }} 条</span>
            <button class="pg" :disabled="itemPage >= Math.ceil(itemTotal / itemPageSize)" @click="changeItemPage(itemPage + 1)">下一页</button>
          </div>
        </section>

        <!-- ============ 分类管理 ============ -->
        <section v-else-if="activeMenu === 'categories'" class="panel">
          <div class="toolbar">
            <div class="search"><span class="muted">共 {{ catRows.length }} 个分类</span></div>
            <button class="btn primary sm" @click="openCatCreate">+ 新增分类</button>
          </div>

          <div class="table-wrap">
            <table class="data-table">
              <thead>
                <tr>
                  <th style="width: 120px">编码</th>
                  <th>名称</th>
                  <th style="width: 140px">父级</th>
                  <th style="width: 90px">藏品数</th>
                  <th style="width: 72px">排序</th>
                  <th style="width: 130px">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-if="catLoading"><td colspan="6" class="empty">加载中…</td></tr>
                <tr v-else-if="!catRows.length"><td colspan="6" class="empty">暂无分类</td></tr>
                <tr v-for="row in catRows" :key="row.id">
                  <td class="code-cell">{{ row.code }}</td>
                  <td class="title-cell">{{ row.name }}</td>
                  <td>{{ row.parentId === 0 ? '顶级' : (categoryMap[row.parentId] ? categoryMap[row.parentId].name : '—') }}</td>
                  <td>
                    <span :class="['tag', catCountMap[row.id] ? 'on' : '']">{{ catCountMap[row.id] || 0 }}</span>
                  </td>
                  <td>{{ row.sortOrder ?? 0 }}</td>
                  <td class="ops">
                    <a class="link" @click="openCatEdit(row)">编辑</a>
                    <a class="link danger" @click="askDeleteCat(row)">删除</a>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>
        </section>

        <!-- ============ 诗笺管理 ============ -->
        <section v-else-if="activeMenu === 'poems'" class="panel">
          <div class="toolbar">
            <div class="search">
              <input v-model="poemKeyword" class="input" placeholder="搜索诗句 / 出处" @keyup.enter="searchPoems" />
              <button class="btn ghost sm" @click="searchPoems">搜索</button>
              <span class="muted">共 {{ poemTotal }} 句</span>
            </div>
            <button class="btn primary sm" @click="openPoemCreate">+ 补录诗笺</button>
          </div>

          <div class="poem-grid" v-if="poems.length">
            <div v-for="p in poems" :key="p.id" class="poem-card">
              <div class="pq">「{{ p.content }}」</div>
              <div class="pmeta">
                <span class="psrc">{{ p.source || '佚名' }}</span>
                <span class="ptime">{{ p.createdAt }}</span>
              </div>
              <div class="pops">
                <a class="link" @click="openPoemEdit(p)">改</a>
                <a class="link danger" @click="askDeletePoem(p)">删</a>
              </div>
            </div>
          </div>
          <div v-else class="table-wrap">
            <div class="empty">{{ poemLoading ? '加载中…' : '暂无诗笺' }}</div>
          </div>

          <div class="pager" v-if="poemTotal > poemPageSize">
            <button class="pg" :disabled="poemPage <= 1" @click="changePoemPage(poemPage - 1)">上一页</button>
            <span class="pg-info">第 {{ poemPage }} 页 / 共 {{ Math.ceil(poemTotal / poemPageSize) }} 页 · {{ poemTotal }} 条</span>
            <button class="pg" :disabled="poemPage >= Math.ceil(poemTotal / poemPageSize)" @click="changePoemPage(poemPage + 1)">下一页</button>
          </div>
        </section>

        <!-- ============ 用户管理 ============ -->
        <section v-else-if="activeMenu === 'users'" class="panel">
          <div class="toolbar">
            <div class="search">
              <input v-model="userKeyword" class="input" placeholder="搜索账号 / 昵称 / 邮箱" @keyup.enter="searchUsers" />
              <button class="btn ghost sm" @click="searchUsers">搜索</button>
            </div>
            <span class="muted">共 {{ userTotal }} 位用户</span>
          </div>

          <div class="table-wrap">
            <table class="data-table">
              <thead>
                <tr>
                  <th style="width: 60px">ID</th>
                  <th>账号</th>
                  <th style="width: 140px">昵称</th>
                  <th>邮箱</th>
                  <th style="width: 120px">角色</th>
                  <th style="width: 150px">注册时间</th>
                  <th style="width: 130px">操作</th>
                </tr>
              </thead>
              <tbody>
                <tr v-if="userLoading"><td colspan="7" class="empty">加载中…</td></tr>
                <tr v-else-if="!users.length"><td colspan="7" class="empty">暂无前台用户</td></tr>
                <tr v-for="u in users" :key="u.id">
                  <td class="code-cell">{{ u.id }}</td>
                  <td class="title-cell">{{ u.account }}</td>
                  <td>{{ u.nickname || '—' }}</td>
                  <td class="summary-cell">{{ u.email || u.phone || '—' }}</td>
                  <td>
                    <span :class="['tag', u.role === 'admin' ? 'on' : '']">{{ u.role === 'admin' ? '管理员' : '普通用户' }}</span>
                  </td>
                  <td class="time-cell">{{ u.createdAt || '—' }}</td>
                  <td class="ops">
                    <a class="link" @click="toggleUserRole(u)">{{ u.role === 'admin' ? '降为普通' : '设为管理' }}</a>
                    <a class="link danger" @click="askDeleteUser(u)">删除</a>
                  </td>
                </tr>
              </tbody>
            </table>
          </div>

          <div class="pager" v-if="userTotal > userPageSize">
            <button class="pg" :disabled="userPage <= 1" @click="changeUserPage(userPage - 1)">上一页</button>
            <span class="pg-info">第 {{ userPage }} 页 / 共 {{ Math.ceil(userTotal / userPageSize) }} 页 · {{ userTotal }} 条</span>
            <button class="pg" :disabled="userPage >= Math.ceil(userTotal / userPageSize)" @click="changeUserPage(userPage + 1)">下一页</button>
          </div>
        </section>
      </div>
    </main>

    <!-- 藏品弹窗 -->
    <div v-if="itemModal.show" class="modal-mask" @click.self="itemModal.show = false">
      <div class="modal">
        <div class="modal-head">
          <h3>{{ itemModal.editing ? '编辑藏品' : '新增藏品' }}</h3>
          <span class="close" @click="itemModal.show = false">×</span>
        </div>
        <div class="modal-body">
          <div class="form-row two">
            <div class="field">
              <label>图标（emoji）</label>
              <input v-model="itemModal.form.icon" class="input" maxlength="4" placeholder="🪶" />
            </div>
            <div class="field">
              <label>排序</label>
              <input v-model.number="itemModal.form.sortOrder" type="number" class="input" placeholder="0" />
            </div>
          </div>
          <div class="field">
            <label>标题 *</label>
            <input v-model="itemModal.form.title" class="input" placeholder="请输入标题" />
          </div>
          <div class="field">
            <label>所属分类</label>
            <select v-model="itemModal.form.categoryId" class="input">
              <option v-for="c in categories" :key="c.id" :value="c.id">{{ c.name }}</option>
            </select>
          </div>
          <div class="field">
            <label>简介</label>
            <textarea v-model="itemModal.form.summary" class="input" rows="2" placeholder="首页卡片展示的简介"></textarea>
          </div>
          <div class="field">
            <label>详情（多段用换行分隔）</label>
            <textarea v-model="itemModal.form.detail" class="input" rows="3" placeholder="详情页正文"></textarea>
          </div>
          <div class="check-row">
            <label class="check"><input type="checkbox" v-model="itemModal.form.featured" /> 首页精选</label>
            <label class="check"><input type="checkbox" v-model="itemModal.form.hot" /> 热门词条</label>
          </div>
        </div>
        <div class="modal-foot">
          <button class="btn ghost sm" @click="itemModal.show = false">取消</button>
          <button class="btn primary sm" :disabled="itemModal.saving" @click="saveItem">
            {{ itemModal.saving ? '保存中…' : '保存' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 分类弹窗 -->
    <div v-if="catModal.show" class="modal-mask" @click.self="catModal.show = false">
      <div class="modal">
        <div class="modal-head">
          <h3>{{ catModal.editing ? '编辑分类' : '新增分类' }}</h3>
          <span class="close" @click="catModal.show = false">×</span>
        </div>
        <div class="modal-body">
          <div class="form-row two">
            <div class="field">
              <label>编码 *</label>
              <input v-model="catModal.form.code" class="input" placeholder="如 jianghu" />
            </div>
            <div class="field">
              <label>排序</label>
              <input v-model.number="catModal.form.sortOrder" type="number" class="input" placeholder="0" />
            </div>
          </div>
          <div class="field">
            <label>名称 *</label>
            <input v-model="catModal.form.name" class="input" placeholder="如 江湖" />
          </div>
          <div class="field">
            <label>父级分类</label>
            <select v-model="catModal.form.parentId" class="input">
              <option :value="0">顶级分类</option>
              <option v-for="c in categories" :key="c.id" :value="c.id">{{ c.name }}</option>
            </select>
          </div>
        </div>
        <div class="modal-foot">
          <button class="btn ghost sm" @click="catModal.show = false">取消</button>
          <button class="btn primary sm" :disabled="catModal.saving" @click="saveCat">
            {{ catModal.saving ? '保存中…' : '保存' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 诗笺弹窗 -->
    <div v-if="poemModal.show" class="modal-mask" @click.self="poemModal.show = false">
      <div class="modal">
        <div class="modal-head">
          <h3>{{ poemModal.editing ? '修改诗笺' : '补录诗笺' }}</h3>
          <span class="close" @click="poemModal.show = false">×</span>
        </div>
        <div class="modal-body">
          <div class="field">
            <label>诗句 *</label>
            <textarea v-model="poemModal.form.content" class="input" rows="3" maxlength="200" placeholder="如：晚来天欲雪，能饮一杯无"></textarea>
          </div>
          <div class="field">
            <label>出处 / 署名</label>
            <input v-model="poemModal.form.source" class="input" maxlength="40" placeholder="如：白居易《问刘十九》" />
          </div>
        </div>
        <div class="modal-foot">
          <button class="btn ghost sm" @click="poemModal.show = false">取消</button>
          <button class="btn primary sm" :disabled="poemModal.saving" @click="savePoem">
            {{ poemModal.saving ? '保存中…' : '保存' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 删除确认 -->
    <div v-if="pendingItem || pendingCat || pendingPoem || pendingUser" class="modal-mask" @click.self="closeConfirm">
      <div class="modal confirm">
        <div class="modal-head"><h3>确认删除</h3></div>
        <div class="modal-body">
          <p>确定要删除
            <b v-if="pendingItem">「{{ pendingItem.title }}」</b>
            <b v-else-if="pendingCat">「{{ pendingCat.name }}」</b>
            <b v-else-if="pendingPoem">「{{ pendingPoem.content }}」</b>
            <b v-else-if="pendingUser">用户「{{ pendingUser.account }}」</b>
            吗？此操作不可撤销。</p>
        </div>
        <div class="modal-foot">
          <button class="btn ghost sm" @click="closeConfirm">取消</button>
          <button class="btn danger sm" v-if="pendingItem" @click="confirmDeleteItem">删除</button>
          <button class="btn danger sm" v-else-if="pendingCat" @click="confirmDeleteCat">删除</button>
          <button class="btn danger sm" v-else-if="pendingPoem" @click="confirmDeletePoem">删除</button>
          <button class="btn danger sm" v-else-if="pendingUser" @click="confirmDeleteUser">删除</button>
        </div>
      </div>
    </div>

    <!-- 提示 -->
    <transition name="toast">
      <div v-if="toast.show" class="toast" :class="toast.type">{{ toast.msg }}</div>
    </transition>
  </div>
</template>

<style scoped>
/* ===========================================================
   后台整体：宣纸底 + 远山淡影
   =========================================================== */
.admin-shell {
  display: flex;
  height: 100vh;
  min-height: 100dvh;
  background:
    radial-gradient(900px 520px at 88% -6%, rgba(201, 163, 92, 0.16), transparent 60%),
    radial-gradient(760px 500px at 22% 108%, rgba(78, 141, 134, 0.14), transparent 62%),
    linear-gradient(160deg, #f3f1e7 0%, #f7f4ea 44%, #eaf0ea 100%);
  overflow: hidden;
}

/* ===========================================================
   侧边栏 —— 由「深墨绿板」改为「宣纸卷 + 竹青晕染」
   底：暖白宣纸渐变，右下角压一层青绿晕染，边缘用金线收口
   =========================================================== */
.admin-sidebar {
  width: 248px;
  flex: 0 0 248px;
  position: relative;
  z-index: 3;
  display: flex;
  flex-direction: column;
  color: var(--ink);
  background:
    radial-gradient(320px 220px at 12% 0%, rgba(201, 163, 92, 0.18), transparent 70%),
    radial-gradient(360px 460px at 100% 88%, rgba(78, 141, 134, 0.22), transparent 72%),
    linear-gradient(178deg, #fbf9f1 0%, #f3f2e6 52%, #e7eee8 100%);
  border-right: 1px solid rgba(201, 163, 92, 0.36);
  box-shadow: 10px 0 34px rgba(30, 43, 40, 0.1), inset -1px 0 0 rgba(255, 255, 255, 0.85);
  overflow: hidden;
}

/* 侧栏右侧一道竖直金线，像卷轴的绫边 */
.admin-sidebar::after {
  content: '';
  position: absolute;
  top: 0;
  right: 7px;
  width: 1px;
  height: 100%;
  background: linear-gradient(
    180deg,
    transparent,
    rgba(163, 127, 61, 0.32) 12%,
    rgba(163, 127, 61, 0.32) 88%,
    transparent
  );
  pointer-events: none;
}

/* 底部青绿水墨晕，增加纵深又不压暗文字 */
.admin-sidebar::before {
  content: '';
  position: absolute;
  left: -60px;
  bottom: -120px;
  width: 320px;
  height: 320px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(78, 141, 134, 0.16), transparent 68%);
  pointer-events: none;
}

/* ---------- 品牌区 ---------- */
.side-brand {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 24px 20px 20px;
  border-bottom: 1px solid rgba(163, 127, 61, 0.22);
  position: relative;
}

.side-seal {
  width: 42px;
  height: 42px;
  flex: 0 0 42px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 19px;
  transform: rotate(-4deg);
  transition: transform 0.45s cubic-bezier(0.22, 0.8, 0.3, 1);
}

.side-brand:hover .side-seal {
  transform: rotate(4deg) scale(1.06);
}

.side-title {
  font-size: 20px;
  letter-spacing: 6px;
  color: var(--ink);
  line-height: 1.25;
}

.side-sub {
  font-size: 10.5px;
  letter-spacing: 1.6px;
  color: rgba(61, 80, 75, 0.55);
  margin-top: 3px;
}

/* ---------- 菜单 ---------- */
.side-menu {
  flex: 1;
  padding: 14px 12px 10px;
  overflow-y: auto;
  position: relative;
  z-index: 1;
}

/* 分组标题：小字 + 金线，把菜单分出层次 */
.menu-group {
  font-size: 10.5px;
  letter-spacing: 4px;
  color: rgba(61, 80, 75, 0.42);
  padding: 14px 14px 7px;
  display: flex;
  align-items: center;
  gap: 8px;
}

.menu-group::after {
  content: '';
  flex: 1;
  height: 1px;
  background: linear-gradient(90deg, rgba(163, 127, 61, 0.34), transparent);
}

.side-menu a {
  position: relative;
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 11px 14px;
  margin-bottom: 3px;
  border-radius: 7px;
  border: 1px solid transparent;
  font-size: 15px;
  letter-spacing: 2.5px;
  color: var(--ink-soft);
  cursor: pointer;
  overflow: hidden;
  transition: color 0.25s, background 0.25s, border-color 0.25s, transform 0.25s, box-shadow 0.25s;
}

/* 图标：默认淡青，选中转白 */
.side-menu a .mi {
  width: 20px;
  text-align: center;
  font-size: 15px;
  color: var(--jade);
  opacity: 0.85;
  transition: color 0.25s, opacity 0.25s, transform 0.35s;
}

/* 悬停扫光：从左掠到右的一道竹青浅晕 */
.side-menu a .mglow {
  position: absolute;
  inset: 0;
  background: linear-gradient(100deg, transparent 20%, rgba(78, 141, 134, 0.14) 50%, transparent 80%);
  transform: translateX(-100%);
  transition: transform 0.6s ease;
  pointer-events: none;
}

.side-menu a:hover {
  color: var(--ink);
  background: rgba(255, 255, 255, 0.72);
  border-color: rgba(201, 163, 92, 0.4);
  box-shadow: 0 6px 16px rgba(30, 43, 40, 0.07);
}

.side-menu a:hover .mglow {
  transform: translateX(100%);
}

.side-menu a:hover .mi {
  transform: translateX(2px) scale(1.1);
}

/* 选中态：青绿渐层 + 左侧鎏金竖条 + 墨印章点缀 */
.side-menu a.active {
  color: #f6f2e6;
  background: linear-gradient(100deg, #2c4f49 0%, #427d74 58%, #4e8d86 100%);
  border-color: rgba(201, 163, 92, 0.5);
  box-shadow:
    0 10px 24px rgba(44, 79, 73, 0.32),
    inset 0 1px 0 rgba(255, 255, 255, 0.16);
}

.side-menu a.active .mi {
  color: var(--gold);
  opacity: 1;
}

/* 选中态左侧金条 */
.side-menu a.active::before {
  content: '';
  position: absolute;
  left: 0;
  top: 50%;
  transform: translateY(-50%);
  width: 3px;
  height: 62%;
  border-radius: 0 3px 3px 0;
  background: linear-gradient(180deg, #e2c489, var(--gold), #a37f3d);
  box-shadow: 0 0 10px rgba(201, 163, 92, 0.7);
}

/* 选中态右侧小圆点（朱砂），像印章落款 */
.side-menu a.active::after {
  content: '';
  position: absolute;
  right: 14px;
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #e6cfa0;
  box-shadow: 0 0 8px rgba(230, 207, 160, 0.9);
}

/* ---------- 侧栏底部用户 ---------- */
.side-foot {
  padding: 14px 16px 16px;
  border-top: 1px solid rgba(163, 127, 61, 0.22);
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.5), rgba(255, 255, 255, 0.1));
  position: relative;
  z-index: 1;
}

.side-user {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 12px;
  min-width: 0;
}

.side-user .avatar {
  width: 36px;
  height: 36px;
  flex: 0 0 36px;
  border-radius: 50%;
  background: linear-gradient(150deg, #4e8d86, #2c4f49);
  color: #f6f2e6;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 15px;
  box-shadow: 0 6px 16px rgba(44, 79, 73, 0.28), inset 0 1px 0 rgba(255, 255, 255, 0.22);
}

.side-user .uinfo {
  min-width: 0;
}

.side-user .uname {
  font-size: 13.5px;
  letter-spacing: 1px;
  color: var(--ink);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.side-user .urole {
  font-size: 10.5px;
  letter-spacing: 2px;
  color: rgba(61, 80, 75, 0.5);
  margin-top: 2px;
}

.side-actions {
  display: flex;
  gap: 14px;
}

.side-actions .link {
  font-size: 12.5px;
  letter-spacing: 1.5px;
  color: rgba(61, 80, 75, 0.65);
  cursor: pointer;
  transition: color 0.2s;
}

.side-actions .link:hover {
  color: var(--jade);
}

.side-actions .link.logout {
  color: rgba(179, 54, 43, 0.75);
}

.side-actions .link.logout:hover {
  color: var(--cinnabar);
}

/* ===========================================================
   主区
   =========================================================== */
.admin-main {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.admin-topbar {
  display: flex;
  justify-content: space-between;
  align-items: flex-end;
  gap: 16px;
  padding: 22px 32px 16px;
  border-bottom: 1px solid rgba(201, 163, 92, 0.26);
  background: rgba(250, 248, 240, 0.66);
  backdrop-filter: blur(10px);
}

.admin-topbar h2 {
  font-size: 24px;
  font-weight: normal;
  letter-spacing: 6px;
  color: var(--ink);
  margin: 0;
}

.admin-topbar .crumb {
  margin: 5px 0 0;
  font-size: 12px;
  letter-spacing: 1.5px;
  color: var(--ink-soft);
  opacity: 0.62;
}

.tb-right {
  display: flex;
  gap: 10px;
  flex-shrink: 0;
}

.tb-btn {
  padding: 7px 16px;
  font-size: 13px;
  letter-spacing: 2px;
  text-indent: 2px;
}

.admin-content {
  flex: 1;
  overflow-y: auto;
  padding: 24px 32px 44px;
}

.panel {
  max-width: 1180px;
}

/* ---------- 统计卡 ---------- */
.stat-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(168px, 1fr));
  gap: 16px;
}

.stat-card {
  position: relative;
  overflow: hidden;
  padding: 22px 20px 18px;
  border-radius: 9px;
  border: 1px solid rgba(201, 163, 92, 0.38);
  background: linear-gradient(160deg, rgba(253, 251, 245, 0.96), rgba(243, 241, 231, 0.9));
  box-shadow: 0 10px 24px rgba(30, 43, 40, 0.08);
  transition: transform 0.3s, box-shadow 0.3s, border-color 0.3s;
}

.stat-card:hover {
  transform: translateY(-4px);
  border-color: rgba(163, 127, 61, 0.62);
  box-shadow: 0 18px 38px rgba(30, 43, 40, 0.14);
}

/* 右上角青绿光晕 */
.stat-card::after {
  content: '';
  position: absolute;
  right: -26px;
  top: -26px;
  width: 92px;
  height: 92px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(78, 141, 134, 0.2), transparent 70%);
  pointer-events: none;
}

/* 装饰符号：虚浮在右上 */
.stat-card .sign {
  position: absolute;
  right: 14px;
  top: 12px;
  font-size: 15px;
  color: rgba(163, 127, 61, 0.5);
}

.stat-card .num {
  font-size: 34px;
  letter-spacing: 1px;
  line-height: 1.1;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

.stat-card .num::after {
  content: '';
  display: block;
  width: 28px;
  height: 2px;
  margin-top: 9px;
  background: linear-gradient(90deg, var(--gold), transparent);
}

.stat-card .lab {
  margin-top: 9px;
  font-size: 13px;
  letter-spacing: 3px;
  color: var(--ink-soft);
}

.stat-card .sub {
  margin-top: 3px;
  font-size: 11px;
  letter-spacing: 1px;
  color: rgba(61, 80, 75, 0.45);
}

/* ---------- 看板卡片区 ---------- */
.board-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 16px;
  margin-top: 18px;
}

.board-card {
  padding: 20px 22px 18px;
  border-radius: 9px;
  border: 1px solid rgba(201, 163, 92, 0.38);
  background: rgba(253, 251, 245, 0.94);
  box-shadow: 0 12px 28px rgba(30, 43, 40, 0.08);
  min-width: 0;
}

.board-card.wide {
  grid-column: 1 / -1;
}

.board-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 16px;
}

.board-head h3 {
  margin: 0;
  font-size: 16px;
  font-weight: normal;
  letter-spacing: 4px;
  color: var(--ink);
}

.board-head .hint {
  font-size: 11.5px;
  letter-spacing: 1px;
  color: rgba(61, 80, 75, 0.5);
}

.board-head .hint.link {
  color: var(--jade);
  cursor: pointer;
  transition: color 0.2s;
}

.board-head .hint.link:hover {
  color: var(--gold-deep);
}

/* 柱状图 */
.bars {
  display: flex;
  align-items: flex-end;
  gap: 8px;
  height: 168px;
  overflow-x: auto;
  padding-bottom: 2px;
}

.bar-col {
  flex: 1 0 34px;
  max-width: 62px;
  display: flex;
  flex-direction: column;
  align-items: center;
  height: 100%;
  min-width: 0;
}

.bar-num {
  font-size: 11.5px;
  color: var(--ink-soft);
  margin-bottom: 4px;
  font-variant-numeric: tabular-nums;
}

.bar-track {
  flex: 1;
  width: 100%;
  display: flex;
  align-items: flex-end;
  justify-content: center;
  min-height: 0;
}

.bar-fill {
  width: 68%;
  min-height: 3px;
  border-radius: 4px 4px 2px 2px;
  background: linear-gradient(180deg, #6aa9a1, #3d6f66);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.35);
  transition: height 0.6s cubic-bezier(0.22, 0.8, 0.3, 1), filter 0.25s;
}

.bar-col:hover .bar-fill {
  filter: brightness(1.12);
  background: linear-gradient(180deg, #c9a35c, #a37f3d);
}

.bar-name {
  margin-top: 7px;
  font-size: 11px;
  letter-spacing: 0.5px;
  color: rgba(61, 80, 75, 0.62);
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 折线图 */
.trend-wrap {
  padding-top: 4px;
}

.trend {
  width: 100%;
  height: 118px;
  display: block;
  overflow: visible;
}

.grid-line {
  stroke: rgba(61, 80, 75, 0.1);
  stroke-width: 1;
  stroke-dasharray: 3 4;
}

.trend-line {
  fill: none;
  stroke: #3d6f66;
  stroke-width: 2;
  stroke-linejoin: round;
  stroke-linecap: round;
}

.trend-dot {
  fill: #fbf9f1;
  stroke: var(--gold-deep);
  stroke-width: 1.6;
  transition: r 0.2s;
}

.trend-dot:hover {
  r: 4;
  fill: var(--gold);
}

.trend-x {
  display: flex;
  justify-content: space-between;
  margin-top: 6px;
  font-size: 10.5px;
  color: rgba(61, 80, 75, 0.5);
}

/* 最新诗笺列表 */
.latest-list {
  list-style: none;
  margin: 0;
  padding: 0;
}

.latest-list li {
  display: flex;
  align-items: baseline;
  gap: 14px;
  padding: 9px 0;
  border-bottom: 1px dashed rgba(201, 163, 92, 0.24);
  min-width: 0;
}

.latest-list li:last-child {
  border-bottom: none;
}

.latest-list .lq {
  flex: 1;
  min-width: 0;
  font-size: 14.5px;
  letter-spacing: 1px;
  color: var(--ink);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.latest-list .ls {
  flex: 0 0 auto;
  font-size: 12px;
  color: var(--jade);
  max-width: 160px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.latest-list .lt {
  flex: 0 0 auto;
  font-size: 11.5px;
  color: rgba(61, 80, 75, 0.45);
  font-variant-numeric: tabular-nums;
}

.empty.small {
  text-align: center;
  padding: 26px;
  color: rgba(61, 80, 75, 0.55);
  font-size: 13px;
  letter-spacing: 2px;
}

.panel-tip {
  margin-top: 20px;
  font-size: 12.5px;
  line-height: 1.95;
  letter-spacing: 1px;
  color: var(--ink-soft);
  opacity: 0.78;
}

/* ---------- 工具栏 ---------- */
.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
  gap: 12px;
  flex-wrap: wrap;
}

.toolbar .search {
  display: flex;
  gap: 8px;
  align-items: center;
  flex-wrap: wrap;
}

.toolbar .search .input {
  width: 240px;
}

.toolbar .muted {
  font-size: 13px;
  letter-spacing: 2px;
  color: var(--ink-soft);
  opacity: 0.8;
}

/* 快捷筛选 */
.filter-tabs {
  display: flex;
  gap: 4px;
  padding: 3px;
  border-radius: 999px;
  background: rgba(61, 80, 75, 0.07);
}

.filter-tabs a {
  padding: 6px 15px;
  border-radius: 999px;
  font-size: 12.5px;
  letter-spacing: 2px;
  color: var(--ink-soft);
  cursor: pointer;
  transition: all 0.22s;
}

.filter-tabs a:hover {
  color: var(--ink);
}

.filter-tabs a.on {
  background: #fdfbf5;
  color: var(--jade);
  box-shadow: 0 2px 8px rgba(30, 43, 40, 0.1);
}

/* ---------- 表格 ---------- */
.table-wrap {
  background: rgba(253, 251, 245, 0.94);
  border: 1px solid rgba(201, 163, 92, 0.38);
  border-radius: 9px;
  overflow: hidden;
  box-shadow: 0 12px 28px rgba(30, 43, 40, 0.08);
}

.data-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 14px;
}

.data-table thead th {
  text-align: left;
  padding: 13px 14px;
  font-weight: normal;
  letter-spacing: 2px;
  background: rgba(78, 141, 134, 0.08);
  color: var(--ink-soft);
  border-bottom: 1px solid rgba(201, 163, 92, 0.3);
  white-space: nowrap;
}

.data-table tbody td {
  padding: 12px 14px;
  border-bottom: 1px solid rgba(201, 163, 92, 0.15);
  color: var(--ink);
  vertical-align: middle;
}

.data-table tbody tr:last-child td {
  border-bottom: none;
}

.data-table tbody tr:hover {
  background: rgba(78, 141, 134, 0.055);
}

.ic-cell {
  font-size: 20px;
  text-align: center;
}

.title-cell {
  font-weight: 500;
  letter-spacing: 1px;
}

.summary-cell {
  color: var(--ink-soft);
  max-width: 300px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.code-cell {
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 12.5px;
  letter-spacing: 0.5px;
  color: var(--ink-soft);
}

.time-cell {
  font-size: 12.5px;
  color: rgba(61, 80, 75, 0.6);
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.empty {
  text-align: center;
  padding: 38px;
  color: var(--ink-soft);
  opacity: 0.72;
  letter-spacing: 2px;
}

.ops {
  white-space: nowrap;
}

.ops .link {
  margin-right: 14px;
  font-size: 13px;
  letter-spacing: 1px;
}

.link {
  color: var(--jade);
  cursor: pointer;
  transition: color 0.2s;
}

.link:hover {
  color: var(--gold-deep);
}

.link.danger {
  color: rgba(179, 54, 43, 0.85);
}

.link.danger:hover {
  color: var(--cinnabar);
}

.tag {
  display: inline-block;
  padding: 2px 10px;
  border-radius: 999px;
  font-size: 12px;
  letter-spacing: 1px;
  background: rgba(61, 80, 75, 0.1);
  color: var(--ink-soft);
  transition: all 0.22s;
}

.tag.on {
  background: rgba(78, 141, 134, 0.18);
  color: #2f6f4f;
}

.tag.clickable {
  cursor: pointer;
  user-select: none;
}

.tag.clickable:hover {
  background: rgba(201, 163, 92, 0.22);
  color: var(--gold-deep);
}

/* ---------- 分页 ---------- */
.pager {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-top: 16px;
  justify-content: flex-end;
}

.pg {
  padding: 8px 16px;
  border: 1px solid rgba(163, 127, 61, 0.5);
  border-radius: 4px;
  background: rgba(253, 251, 245, 0.9);
  color: var(--ink);
  font-family: inherit;
  font-size: 13px;
  letter-spacing: 2px;
  cursor: pointer;
  transition: all 0.2s;
}

.pg:hover:not(:disabled) {
  border-color: var(--gold-deep);
  background: rgba(201, 163, 92, 0.14);
}

.pg:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

.pg-info {
  font-size: 13px;
  letter-spacing: 1px;
  color: var(--ink-soft);
}

/* ---------- 诗笺卡片 ---------- */
.poem-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(272px, 1fr));
  gap: 14px;
}

.poem-card {
  position: relative;
  padding: 20px 20px 16px;
  border-radius: 8px;
  border: 1px solid rgba(201, 163, 92, 0.4);
  background: linear-gradient(160deg, rgba(253, 251, 245, 0.97), rgba(246, 243, 232, 0.92));
  box-shadow: 0 8px 22px rgba(30, 43, 40, 0.07);
  transition: transform 0.28s, box-shadow 0.28s, border-color 0.28s;
  overflow: hidden;
}

/* 左侧一道朱砂细线，像诗笺的朱丝栏 */
.poem-card::before {
  content: '';
  position: absolute;
  left: 0;
  top: 14px;
  bottom: 14px;
  width: 2px;
  background: linear-gradient(180deg, transparent, rgba(179, 54, 43, 0.4), transparent);
}

.poem-card:hover {
  transform: translateY(-3px);
  border-color: rgba(163, 127, 61, 0.65);
  box-shadow: 0 16px 34px rgba(30, 43, 40, 0.13);
}

.poem-card .pq {
  font-size: 15.5px;
  line-height: 1.85;
  letter-spacing: 1px;
  color: var(--ink);
  min-height: 56px;
  word-break: break-word;
}

.poem-card .pmeta {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  margin-top: 10px;
  padding-top: 10px;
  border-top: 1px dashed rgba(201, 163, 92, 0.3);
  font-size: 11.5px;
}

.poem-card .psrc {
  color: var(--jade);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.poem-card .ptime {
  color: rgba(61, 80, 75, 0.45);
  flex-shrink: 0;
  font-variant-numeric: tabular-nums;
}

.poem-card .pops {
  position: absolute;
  right: 12px;
  top: 12px;
  display: flex;
  gap: 10px;
  opacity: 0;
  transform: translateY(-4px);
  transition: all 0.25s;
}

.poem-card:hover .pops {
  opacity: 1;
  transform: translateY(0);
}

.poem-card .pops .link {
  font-size: 12px;
  padding: 2px 8px;
  border-radius: 3px;
  background: rgba(253, 251, 245, 0.94);
  box-shadow: 0 2px 8px rgba(30, 43, 40, 0.12);
}

/* ---------- 按钮尺寸 ---------- */
.btn.sm {
  padding: 9px 20px;
  font-size: 14px;
  letter-spacing: 4px;
  text-indent: 4px;
}

.btn.ghost.sm:hover {
  transform: none;
}

.btn.danger {
  background: linear-gradient(120deg, #a83a2f, #c0523f);
  color: #f8f2e4;
  box-shadow: 0 8px 20px rgba(168, 58, 47, 0.3);
}

.btn.danger:hover {
  transform: translateY(-2px);
}

.btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

/* ---------- 表单控件 ---------- */
.input {
  width: 100%;
  padding: 10px 12px;
  border: 1px solid rgba(61, 80, 75, 0.25);
  border-radius: 4px;
  background: #fff;
  font-family: inherit;
  font-size: 14px;
  color: var(--ink);
  transition: border-color 0.2s, box-shadow 0.2s;
}

.input:focus {
  outline: none;
  border-color: var(--jade);
  box-shadow: 0 0 0 3px rgba(78, 141, 134, 0.15);
}

textarea.input {
  resize: vertical;
  line-height: 1.6;
}

/* ---------- 弹窗 ---------- */
.modal-mask {
  position: fixed;
  inset: 0;
  z-index: 50;
  background: rgba(30, 43, 40, 0.42);
  display: flex;
  align-items: center;
  justify-content: center;
  backdrop-filter: blur(3px);
  animation: fade-in 0.2s ease;
}

@keyframes fade-in {
  from { opacity: 0; }
  to { opacity: 1; }
}

.modal {
  width: 520px;
  max-width: 92vw;
  max-height: 88vh;
  overflow-y: auto;
  background: #fbf9f3;
  border: 1px solid rgba(201, 163, 92, 0.5);
  border-radius: 10px;
  box-shadow: 0 30px 80px rgba(30, 43, 40, 0.4);
  animation: pop-in 0.22s cubic-bezier(0.22, 0.8, 0.3, 1);
}

@keyframes pop-in {
  from { opacity: 0; transform: translateY(14px) scale(0.98); }
  to { opacity: 1; transform: translateY(0) scale(1); }
}

.modal.confirm {
  width: 430px;
}

.modal-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 18px 22px;
  border-bottom: 1px solid rgba(201, 163, 92, 0.3);
}

.modal-head h3 {
  margin: 0;
  font-size: 18px;
  font-weight: normal;
  letter-spacing: 4px;
  color: var(--ink);
}

.modal-head .close {
  font-size: 24px;
  line-height: 1;
  color: var(--ink-soft);
  cursor: pointer;
  opacity: 0.6;
}

.modal-head .close:hover {
  opacity: 1;
  color: var(--cinnabar);
}

.modal-body {
  padding: 20px 22px;
}

.modal-body p {
  margin: 0;
  font-size: 14.5px;
  line-height: 1.9;
  letter-spacing: 1px;
  color: var(--ink-soft);
}

.modal-body p b {
  color: var(--cinnabar);
  font-weight: normal;
}

.modal-body .field {
  margin-bottom: 16px;
}

.modal-body label {
  display: block;
  font-size: 13px;
  letter-spacing: 2px;
  color: var(--ink-soft);
  margin-bottom: 6px;
}

.form-row.two {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 14px;
}

.check-row {
  display: flex;
  gap: 24px;
  margin-top: 4px;
}

.check {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  letter-spacing: 2px;
  color: var(--ink);
  cursor: pointer;
}

.check input {
  width: 16px;
  height: 16px;
  accent-color: var(--jade);
}

.modal-foot {
  display: flex;
  justify-content: flex-end;
  gap: 12px;
  padding: 16px 22px;
  border-top: 1px solid rgba(201, 163, 92, 0.3);
}

/* ---------- 提示 toast ---------- */
.toast {
  position: fixed;
  top: 24px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 80;
  padding: 12px 26px;
  border-radius: 6px;
  font-size: 14px;
  letter-spacing: 2px;
  color: #f8f2e4;
  background: rgba(36, 56, 50, 0.95);
  box-shadow: 0 14px 36px rgba(30, 43, 40, 0.35);
}

.toast.ok {
  background: linear-gradient(120deg, #2f6f4f, #3d6f66);
}

.toast.err {
  background: linear-gradient(120deg, #a83a2f, #c0523f);
}

.toast-enter-active,
.toast-leave-active {
  transition: all 0.3s ease;
}

.toast-enter-from,
.toast-leave-to {
  opacity: 0;
  transform: translate(-50%, -10px);
}

/* ---------- 响应式 ---------- */
@media (max-width: 1100px) {
  .board-grid {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 760px) {
  .admin-sidebar {
    width: 66px;
    flex-basis: 66px;
  }
  .side-brand {
    justify-content: center;
    padding: 18px 8px;
  }
  .side-brand .brand-text,
  .side-menu a .mt,
  .menu-group,
  .side-foot .uinfo,
  .side-actions {
    display: none;
  }
  .side-menu {
    padding: 12px 8px;
  }
  .side-menu a {
    justify-content: center;
    padding: 13px 0;
  }
  .side-menu a.active::after {
    right: 7px;
  }
  .side-foot {
    display: flex;
    justify-content: center;
    padding: 12px 8px;
  }
  .side-user {
    margin-bottom: 0;
  }
  .admin-content {
    padding: 18px 16px 32px;
  }
  .admin-topbar {
    padding: 16px 16px 12px;
    align-items: center;
  }
  .admin-topbar h2 {
    font-size: 20px;
    letter-spacing: 3px;
  }
  .crumb {
    display: none;
  }
  .form-row.two {
    grid-template-columns: 1fr;
  }
  .toolbar .search .input {
    width: 100%;
  }
}
</style>
