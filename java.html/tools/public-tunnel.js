/**
 * 公网通道小助手
 *
 * 作用：把本机 http://127.0.0.1:5173 映射成一个公网 https 地址，
 *       任何网络下的人点开都能登录、注册，数据仍然写进本机 MySQL。
 *
 * 两种通道，自动择优：
 *   ① cloudflared（tools/cloudflared.exe，推荐）：地址形如
 *      https://xxx-yyy-zzz.trycloudflare.com，**没有中间警告页**，直接是站点。
 *   ② serveo.net（系统/Git 自带的 ssh，无需下载）：地址形如
 *      https://xxx.serveousercontent.com，但免费版会先弹一页
 *      「Serveo Browser Warning / Continue to Site」，点一下才能进站点。
 *      ②仅作为 ① 不可用时的兜底。
 *
 * 用法：由 start-public.bat 调用，也可手动 `node tools/public-tunnel.js`
 *
 * 说明：
 * - 地址每次启动都会变（免费版不支持固定域名），启动后打印在窗口里，
 *   同时写入根目录「公网地址.txt」。
 * - 断线自动重连（重连后地址会变）。
 * - 关掉窗口 = 断开公网通道，本机 / 局域网访问不受影响。
 */
const { spawn } = require('child_process')
const net = require('net')
const fs = require('fs')
const path = require('path')

const ROOT = path.resolve(__dirname, '..')
const LOCAL_PORT = 5173
const URL_FILE = path.join(ROOT, '公网地址.txt')
const CF_EXE = path.join(__dirname, 'cloudflared.exe')

/** serveo 兜底时依次尝试的 ssh 客户端（Windows 自带 OpenSSH 不一定装了，Git 自带的更常见） */
const SSH_CANDIDATES = [
  'C:\\Windows\\System32\\OpenSSH\\ssh.exe',
  'D:\\git\\usr\\bin\\ssh.exe',
  'C:\\Program Files\\Git\\usr\\bin\\ssh.exe',
  'C:\\Program Files (x86)\\Git\\usr\\bin\\ssh.exe',
  'ssh',
]

function pickSsh() {
  for (const p of SSH_CANDIDATES) {
    if (p === 'ssh') return p
    try {
      if (fs.existsSync(p)) return p
    } catch {
      /* ignore */
    }
  }
  return 'ssh'
}

/** 探测本机端口是否已监听（前端没起来就不用连隧道了） */
function portAlive(port, cb) {
  const sock = net.connect({ host: '127.0.0.1', port }, () => {
    sock.destroy()
    cb(true)
  })
  sock.setTimeout(1500)
  sock.on('error', () => cb(false))
  sock.on('timeout', () => {
    sock.destroy()
    cb(false)
  })
}

let urlShown = false
let current = null // 当前通道的 child

function showUrl(url, provider) {
  if (urlShown) return
  urlShown = true
  const line = '='.repeat(68)
  console.log('\n' + line)
  console.log(`  公网地址（通道：${provider}）—— 复制发给别人，任何网络都能打开：`)
  console.log('  ' + url)
  console.log(line)
  if (provider === 'serveo') {
    console.log('  提示：serveo 免费版首次打开会先出现一页 Serveo 警告，')
    console.log('        点「Continue to Site」即可进入站点（只需点一次）。')
    console.log(line + '\n')
  } else {
    console.log('')
  }
  try {
    fs.writeFileSync(
      URL_FILE,
      `公网地址：${url}\n通道：${provider}\n生成时间：${new Date().toLocaleString('zh-CN')}\n` +
        `说明：地址在本次通道存活期间有效；关掉 start-public.bat 或断网后失效，重开会换新地址。\n` +
        (provider === 'serveo' ? '注意：serveo 免费版首次访问会有一页安全提示，点「Continue to Site」进入。\n' : ''),
      'utf8'
    )
  } catch (e) {
    console.log('[提示] 公网地址.txt 写入失败：' + e.message)
  }
}

function relay(child, provider, onUrl) {
  const handle = (buf) => {
    const text = buf.toString('utf8')
    const m = text.match(/https:\/\/[a-zA-Z0-9._-]+/)
    if (m) onUrl(m[0])
    if (provider === 'cloudflared') {
      // cloudflared 原始输出里箭头/制表符很多，精简一下再打印
      text
        .split(/\r?\n/)
        .filter((l) => l.trim())
        .forEach((l) => console.log('  ' + l.replace(/\x1b\[[0-9;]*m/g, '')))
    } else {
      process.stdout.write(text)
    }
  }
  child.stdout.on('data', handle)
  child.stderr.on('data', handle)
}

function startCloudflared() {
  console.log('[通道] 使用 cloudflared（无警告页，推荐）')
  console.log('[连接] 正在向 Cloudflare 申请公网地址，通常 3-10 秒...\n')
  const child = spawn(
    CF_EXE,
    ['tunnel', '--url', `http://127.0.0.1:${LOCAL_PORT}`, '--no-autoupdate'],
    { stdio: ['ignore', 'pipe', 'pipe'] }
  )
  current = child
  relay(child, 'cloudflared', (url) => {
    if (url.includes('trycloudflare.com')) showUrl(url, 'cloudflared')
  })
  child.on('error', (e) => {
    console.log(`[警告] cloudflared 启动失败（${e.message}），改用 serveo 兜底`)
    startServeo()
  })
  child.on('exit', (code) => {
    console.log(`\n[断开] cloudflared 通道已关闭（code=${code}），5 秒后重连...`)
    urlShown = false
    setTimeout(startCloudflared, 5000)
  })
}

function startServeo() {
  const ssh = pickSsh()
  console.log(`[通道] 使用 serveo.net（ssh：${ssh}）`)
  console.log('[连接] 正在申请公网地址，通常 3-10 秒...\n')
  const child = spawn(
    ssh,
    [
      '-o', 'StrictHostKeyChecking=no',
      '-o', 'UserKnownHostsFile=NUL',
      '-o', 'ServerAliveInterval=20',
      '-o', 'ServerAliveCountMax=3',
      '-o', 'ExitOnForwardFailure=yes',
      '-R', `80:localhost:${LOCAL_PORT}`,
      'serveo.net',
    ],
    { stdio: ['ignore', 'pipe', 'pipe'] }
  )
  current = child
  relay(child, 'serveo', (url) => {
    if (url.includes('serveo')) showUrl(url, 'serveo')
  })
  child.on('error', (e) => {
    console.log(`[错误] 无法启动 ssh（${e.message}）`)
    console.log('       请确认已安装 Git（自带 ssh），或手动上网找内网穿透工具。')
    process.exit(1)
  })
  child.on('exit', (code) => {
    console.log(`\n[断开] serveo 通道已关闭（code=${code}），5 秒后重连...`)
    urlShown = false
    setTimeout(startServeo, 5000)
  })
}

function main() {
  if (fs.existsSync(CF_EXE)) {
    startCloudflared()
  } else {
    console.log('[提示] 未找到 tools\\cloudflared.exe，改用 serveo 兜底通道')
    startServeo()
  }
}

portAlive(LOCAL_PORT, (ok) => {
  if (!ok) {
    console.log(`[错误] 本机 ${LOCAL_PORT} 端口没有服务在跑。`)
    console.log('       请先双击 start-all.bat（后端 9090 + 前端 5173 都要在线），再跑本脚本。')
    process.exit(1)
  }
  main()
})

process.on('SIGINT', () => {
  if (current) current.kill()
  process.exit(0)
})
