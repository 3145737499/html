import { fileURLToPath, URL } from 'node:url'
import { defineConfig } from 'vite'
import vue from '@vitejs/plugin-vue'

// https://vite.dev/config/
export default defineConfig({
  plugins: [vue()],
  resolve: {
    alias: {
      '@': fileURLToPath(new URL('./src', import.meta.url)),
    },
  },
  server: {
    port: 5173,
    // 端口被占用时直接报错退出，绝不偷偷换到 5174：
    // 换了端口后 /api 代理与内网穿透（固定指向 5173）全部失效，别人就打不开、注册不了。
    strictPort: true,
    // 监听所有网卡(0.0.0.0)：本机 localhost/127.0.0.1 与局域网任意 IP 均可访问
    host: '0.0.0.0',
    // 放开 Host 校验：经内网穿透 / 公网域名（xxx.serveo.net、xxx.loca.lt 等）访问时，
    // Vite 6 默认只回「Blocked request. This host is not allowed.」并拒绝请求，
    // 表现就是「别人根本打不开页面」。设为 true 后任意域名都能访问。
    allowedHosts: true,
    open: true,
    // 开发环境下把 /api 代理到本机后端（9090）。
    // 用 127.0.0.1 环回地址而非局域网 IP：后端地址随本机 IP 变化也不影响，
    // 根治旧版「connect ECONNREFUSED 192.168.68.30:9090」导致注册/登录全部失败的问题。
    proxy: {
      '/api': {
        target: 'http://127.0.0.1:9090',
        changeOrigin: true,
        // 【关键】浏览器发同源 POST（登录/注册）时会带上 Origin 头，例如
        //   http://192.168.68.30:5173（局域网）或 https://xxx.trycloudflare.com（公网）
        // 后端 CorsConfig 的白名单只有 localhost/127.0.0.1，于是直接返回
        //   403 "Invalid CORS request"
        // 表现就是「本机自己登录注册都正常，别人一按就失败」。
        // 这些请求本来就是经 Vite 代理的同源请求，根本不需要 CORS，
        // 所以在转发前把 Origin 去掉，后端就不会再拦。（2026-11-16 修复）
        configure: (proxy) => {
          proxy.on('proxyReq', (proxyReq) => {
            proxyReq.removeHeader('origin')
          })
        },
      },
    },
  },
})
