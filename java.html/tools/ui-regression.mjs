/**
 * 浏览器端 UI 回归（零依赖，只用 Node 22 内置 http / fetch / WebSocket + Chrome CDP）
 *
 * 用法：先启动后端(9090)与前端 dev server(5173)，再
 *   node tools/ui-regression.mjs
 *
 * 覆盖：登录页第三方按钮、注册模式「邮箱验证码」切换、演示码自动填入，
 *      登录态下首页 / 个人中心（听雨知音徽章）/ 游戏页（佛系模式），并收集控制台错误。
 */
import { spawn } from 'node:child_process'
import http from 'node:http'

const CHROME = 'C:\\Program Files (x86)\\Google\\Chrome\\Application\\chrome.exe'
const PROFILE = 'C:\\Users\\Administrator\\AppData\\Local\\Temp\\boonie-cdp'
const BASE = 'http://127.0.0.1:5173'
const API = 'http://127.0.0.1:9090/api'
const sleep = (ms) => new Promise((r) => setTimeout(r, ms))
const get = (url) => new Promise((res, rej) =>
  http.get(url, (r) => { let s = ''; r.on('data', (c) => (s += c)); r.on('end', () => res(s)) }).on('error', rej))

let chrome
const errors = []

async function main() {
  // 等待后端就绪
  for (let i = 0; i < 40; i++) {
    try { const h = await fetch(API + '/health'); if (h.ok) break } catch { /* 继续等 */ }
    await sleep(500)
  }
  const lr = await fetch(API + '/auth/social', {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ provider: 'qq' }),
  }).then((r) => r.json())
  if (!lr.success) throw new Error('后端 social 登录失败: ' + lr.message)
  console.log('BACKEND_TOKEN=OK account=' + lr.data)

  chrome = spawn(CHROME, [
    '--headless=new', '--disable-gpu', '--no-sandbox', '--disable-dev-shm-usage',
    '--remote-debugging-port=9222', '--remote-allow-origins=*',
    '--user-data-dir=' + PROFILE, '--window-size=1440,900', 'about:blank',
  ], { stdio: 'ignore' })

  let tabs
  for (let i = 0; i < 40; i++) {
    try { tabs = JSON.parse(await get('http://127.0.0.1:9222/json/list')); if (tabs?.length) break } catch { /* 继续等 */ }
    await sleep(400)
  }
  const page = tabs?.find((t) => t.type === 'page')
  if (!page) throw new Error('无法连接 Chrome CDP')

  const ws = new WebSocket(page.webSocketDebuggerUrl)
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej })
  let seq = 0
  const waiters = new Map()
  ws.onmessage = (evt) => {
    const m = JSON.parse(evt.data)
    if (m.id && waiters.has(m.id)) { waiters.get(m.id)(m); waiters.delete(m.id) }
    if (m.method === 'Log.entryAdded' && m.params.entry.level === 'error') errors.push('LOG: ' + m.params.entry.text)
    if (m.method === 'Runtime.exceptionThrown') {
      errors.push('EXCEPTION: ' + (m.params.exceptionDetails.exception?.description || m.params.exceptionDetails.text || ''))
    }
    if (m.method === 'Runtime.consoleAPICalled' && m.params.type === 'error') {
      errors.push('CONSOLE: ' + (m.params.args?.[0]?.value || m.params.args?.[0]?.description || ''))
    }
  }
  const cmd = (method, params = {}) => new Promise((res) => {
    const id = ++seq; waiters.set(id, res); ws.send(JSON.stringify({ id, method, params }))
  })
  const ev = async (expr) => {
    const r = await cmd('Runtime.evaluate', { expression: expr, returnByValue: true, awaitPromise: true })
    if (r.result?.exceptionDetails) return { __err: r.result.exceptionDetails.text }
    return r.result?.result?.value
  }
  await cmd('Log.enable'); await cmd('Runtime.enable'); await cmd('Page.enable')

  // ---------- 1. 登录页 ----------
  await cmd('Page.navigate', { url: BASE + '/' }); await sleep(1500)
  // Chrome 复用 user-data-dir 会残留上次注入的登录态，必须先清空并重载，保证登录页可重复验证
  await ev('localStorage.clear(); setTimeout(()=>location.reload(),50); true')
  await sleep(1800)
  await cmd('Page.navigate', { url: BASE + '/#/login' }); await sleep(1600)
  let t = (await ev('document.body.innerText')) || ''
  console.log('PAGE login:', /离\s*恨\s*烟|入\s*阁/.test(t) ? 'OK' : 'FAIL', 'len=' + t.length)
  console.log('  social buttons:', await ev("document.querySelectorAll('.social button').length"))
  console.log('  backend warn:', await ev("document.querySelector('.backend-warn')?.innerText || 'none'"))

  // 切到注册，检查验证方式切换
  await ev("[...document.querySelectorAll('a')].find(e=>e.innerText.includes('立即注册'))?.click(); true")
  await sleep(700)
  console.log('REGISTER mode:', await ev("document.querySelector('.brand h1')?.innerText"))
  console.log('  way-switch:', await ev("document.querySelector('.way-switch')?.innerText"))
  await ev("[...document.querySelectorAll('.way-switch button')].find(e=>e.innerText.includes('邮箱'))?.click(); true")
  await sleep(700)
  console.log('  email/code inputs:', await ev("!!document.querySelector('#regemail')"), await ev("!!document.querySelector('#emailcode')"))

  // 填邮箱 -> 获取验证码（演示模式应自动回填）
  await ev("(()=>{const i=document.querySelector('#regemail');if(!i)return false;const s=Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype,'value').set;s.call(i,'uitest@boonie.demo');i.dispatchEvent(new Event('input',{bubbles:true}));return true})()")
  await sleep(200)
  await ev("[...document.querySelectorAll('.code-btn')].find(e=>e.innerText.includes('获取验证码'))?.click(); true")
  await sleep(2000)
  console.log('  demo code auto-filled:', await ev("document.querySelector('#emailcode')?.value"))
  console.log('  demo hint:', await ev("document.querySelector('.demo-hint')?.innerText || 'none'"))

  // ---------- 2. 登录态下三个页面 ----------
  await ev("localStorage.setItem('bb_token'," + JSON.stringify(lr.token) + ");localStorage.setItem('bb_refresh'," + JSON.stringify(lr.refreshToken) + ");true")
  await cmd('Page.navigate', { url: BASE + '/#/home' }); await sleep(2200)
  t = (await ev('document.body.innerText')) || ''
  console.log('PAGE home:', /阁中珍藏|卷首语|热搜/.test(t) ? 'OK' : 'CHECK', 'len=' + t.length, '|', t.slice(0, 70).replace(/\n/g, ' '))

  await cmd('Page.navigate', { url: BASE + '/#/profile' }); await sleep(2400)
  t = (await ev('document.body.innerText')) || ''
  console.log('PAGE profile:', /江湖行录|文气|成就/.test(t) ? 'OK' : 'CHECK', 'len=' + t.length)
  console.log('  identity card:', await ev("!!document.querySelector('.pf-identity')"))
  // 成就墙在「成就徽章」tab 内，点击后才渲染
  await ev("[...document.querySelectorAll('button')].find(e=>e.innerText.includes('成就徽章'))?.click(); true")
  await sleep(1600)
  t = (await ev('document.body.innerText')) || ''
  console.log('  成就徽章 tab:', /听雨知音/.test(t) ? 'OK' : 'MISSING', '|', (t.match(/已解锁\s*\d+\s*\/\s*\d+/) || [''])[0])
  console.log('  rain badge:', await ev("[...document.querySelectorAll('.pf-badge')].filter(e=>e.innerText.includes('听雨知音')).map(e=>e.innerText)"))

  await cmd('Page.navigate', { url: BASE + '/#/game' }); await sleep(2400)
  t = (await ev('document.body.innerText')) || ''
  console.log('PAGE game:', /听雨|伞/.test(t) ? 'OK' : 'CHECK', 'len=' + t.length)
  console.log('  佛系 button:', await ev("[...document.querySelectorAll('button')].some(e=>e.innerText.includes('佛系'))"))

  console.log('CONSOLE_ERRORS=' + errors.length)
  errors.slice(0, 12).forEach((e) => console.log('  ' + e.slice(0, 220)))
  ws.close()
}

main().catch((e) => { console.error('FATAL ' + e.message); process.exitCode = 1 })
  .finally(() => { if (chrome) chrome.kill() })
