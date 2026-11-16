/**
 * 后台管理 API 层
 * 对接 Spring Boot 后端 /api/admin/*（开发环境经 Vite 代理转发到 http://192.168.68.30:9090）
 * 所有接口均需在请求头携带 Authorization: Bearer <token>（token 来自登录后 localStorage 的 bb_token）
 * 统一返回结构：{ success, message, data }；未登录返回 { success:false, code:401, message:"未登录或登录已失效…" }
 */

const BASE = '/api/admin'

/** 从 localStorage 读取登录令牌（与 user store 的持久化键保持一致） */
function token() {
  try {
    return localStorage.getItem('bb_token') || ''
  } catch {
    return ''
  }
}

async function request(path, options = {}) {
  const headers = { 'Content-Type': 'application/json' }
  const t = token()
  if (t) headers['Authorization'] = 'Bearer ' + t

  let res
  try {
    res = await fetch(`${BASE}${path}`, { headers, ...options })
  } catch {
    return { success: false, message: '网络异常，无法连接服务器' }
  }

  if (res.status === 401) {
    return { success: false, code: 401, message: '登录已失效，请重新登录' }
  }
  if (res.status === 403) {
    return { success: false, code: 403, message: '该账号无后台管理权限' }
  }
  if (!res.ok) {
    return { success: false, message: `服务异常（HTTP ${res.status}），请稍后再试` }
  }
  return res.json()
}

function get(path) {
  return request(path, { method: 'GET' })
}
function post(path, body = {}) {
  return request(path, { method: 'POST', body: JSON.stringify(body) })
}
function put(path, body = {}) {
  return request(path, { method: 'PUT', body: JSON.stringify(body) })
}
function del(path) {
  return request(path, { method: 'DELETE' })
}

/* ---------------- 内容条目（app_item） ---------------- */

/** 分页列表：{ page, pageSize, keyword } -> { success, data:{ items, total, page, pageSize } } */
export function fetchItems({ page = 1, pageSize = 10, keyword = '' } = {}) {
  const kw = encodeURIComponent(keyword || '')
  return get(`/items?page=${page}&pageSize=${pageSize}&keyword=${kw}`)
}

/** 详情 */
export function fetchItem(id) {
  return get(`/items/${id}`)
}

/** 新增 */
export function createItem(body) {
  return post('/items', body)
}

/** 修改 */
export function updateItem(id, body) {
  return put(`/items/${id}`, body)
}

/** 删除 */
export function removeItem(id) {
  return del(`/items/${id}`)
}

/* ---------------- 分类（app_category） ---------------- */

/** 列表 */
export function fetchCategories() {
  return get('/categories')
}

/** 新增 */
export function createCategory(body) {
  return post('/categories', body)
}

/** 修改 */
export function updateCategory(id, body) {
  return put(`/categories/${id}`, body)
}

/** 删除 */
export function removeCategory(id) {
  return del(`/categories/${id}`)
}

/* ---------------- 当前管理员信息 ---------------- */

/** 取当前登录管理员：{ success, data:{ account, role, isAdmin } } */
export function fetchProfile() {
  return get('/me')
}

/* ---------------- 概览看板 ---------------- */

/**
 * 后台数据看板（一次拿齐，不用为了几个数字拉全量列表）
 * -> { data: { stats:{itemTotal,categoryTotal,featured,hot,poemTotal,userTotal,listenRain},
 *              cats:[{id,name,count}], trend:[{day,count}], latest:[{id,content,source,createdAt}] } }
 */
export function fetchDashboard() {
  return get('/dashboard')
}

/* ---------------- 众声诗笺（app_poem） ---------------- */

/** 分页列表：{ page, pageSize, keyword } -> { data:{ items, total, page, pageSize } } */
export function fetchPoems({ page = 1, pageSize = 10, keyword = '' } = {}) {
  const kw = encodeURIComponent(keyword || '')
  return get(`/poems?page=${page}&pageSize=${pageSize}&keyword=${kw}`)
}

/** 后台补录一句 */
export function createPoem(body) {
  return post('/poems', body)
}

/** 修改留句 */
export function updatePoem(id, body) {
  return put(`/poems/${id}`, body)
}

/** 删除留句 */
export function removePoem(id) {
  return del(`/poems/${id}`)
}

/* ---------------- 前台用户（app_user） ---------------- */

/** 分页列表：返回字段不含 password */
export function fetchUsers({ page = 1, pageSize = 10, keyword = '' } = {}) {
  const kw = encodeURIComponent(keyword || '')
  return get(`/users?page=${page}&pageSize=${pageSize}&keyword=${kw}`)
}

/** 调整用户角色：role = 'user' | 'admin' */
export function updateUserRole(id, role) {
  return put(`/users/${id}/role`, { role })
}

/** 删除用户 */
export function removeUser(id) {
  return del(`/users/${id}`)
}

/* ---------------- 导出 ---------------- */

/**
 * 下载 CSV（浏览器直接触发下载，不用 fetch，避免和 JSON 解析打架）
 * type: items | categories | poems | users
 * 注意：导出接口同样要带 token，这里用 fetch + blob 再触发 a 标签下载
 */
export async function exportCsv(type) {
  const headers = {}
  const t = token()
  if (t) headers['Authorization'] = 'Bearer ' + t

  let res
  try {
    res = await fetch(`${BASE}/export/${type}`, { headers })
  } catch {
    return { success: false, message: '网络异常，导出失败' }
  }
  if (res.status === 401) return { success: false, code: 401, message: '登录已失效，请重新登录' }
  if (!res.ok) return { success: false, message: `导出失败（HTTP ${res.status}）` }

  const blob = await res.blob()
  // 优先用后端给的 filename*（带中文名），失败则退回默认名
  let filename = `export-${type}.csv`
  const cd = res.headers.get('Content-Disposition') || ''
  const m = cd.match(/filename\*=UTF-8''([^;]+)/i)
  if (m) {
    try {
      filename = decodeURIComponent(m[1])
    } catch {
      /* 保留默认名 */
    }
  }

  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = filename
  document.body.appendChild(a)
  a.click()
  document.body.removeChild(a)
  setTimeout(() => URL.revokeObjectURL(url), 1000)
  return { success: true, filename }
}
