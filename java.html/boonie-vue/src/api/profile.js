/**
 * 个人中心 API（均需登录，token 从 localStorage bb_token 读取）
 *   GET  /api/profile              -> { success, data:{ account, nickname, role, points, level,
 *                                       levelProgress, nextPoints, stats, favorites, visits, poems } }
 *   GET  /api/profile/favorite?itemId= -> { success, data:{ favorited } }
 *   POST /api/profile/favorite {itemId} -> toggle { success, data:{ favorited, count } }
 *   POST /api/profile/visit {itemId}    -> 记录足迹
 */

function token() {
  try { return localStorage.getItem('bb_token') || '' } catch { return '' }
}

async function request(path, options = {}) {
  const headers = { 'Content-Type': 'application/json' }
  const t = token()
  if (t) headers['Authorization'] = 'Bearer ' + t
  try {
    const res = await fetch(`/api/profile${path}`, { headers, ...options })
    return await res.json()
  } catch {
    return { success: false, message: '江湖信号不通，稍后再试', data: null }
  }
}

export function fetchProfileSummary() {
  return request('')
}

export function checkFavorite(itemId) {
  return request(`/favorite?itemId=${encodeURIComponent(itemId)}`)
}

export function toggleFavorite(itemId) {
  return request('/favorite', { method: 'POST', body: JSON.stringify({ itemId }) })
}

export function recordVisit(itemId) {
  return request('/visit', { method: 'POST', body: JSON.stringify({ itemId }) })
}

/** 成就徽章墙 -> { success, data:{ items:[{code,name,desc,icon,unlocked,current,target,progress}], unlocked, total } } */
export function fetchAchievements() {
  return request('/achievements')
}

/** 上报听雨最高分（后端按账号取历史最佳）-> { success, data:{ best, isNewRecord } } */
export function reportRainScore(score) {
  return request('/rain', { method: 'POST', body: JSON.stringify({ score }) })
}

/** 修改昵称 -> { success, data:{ nickname } } */
export function updateNickname(nickname) {
  return request('/nickname', { method: 'POST', body: JSON.stringify({ nickname }) })
}
