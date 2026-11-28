import { fileURLToPath, URL } from 'node:url'
import vue from '@vitejs/plugin-vue'
import { defineConfig, loadEnv } from 'vite'

/**
 * 开发环境通过 proxy 把 /api、/files、/ws 转发到后端，避免跨域问题；
 * 生产环境由 Nginx 反向代理（见 nginx.conf）。
 * 后端地址从环境变量 VITE_API_TARGET 读取（见 .env.development / .env.example），
 * 代码中不内置主机地址。
 *
 * 【A-1 提速 · CDN 动静分离】
 * - base 读取 VITE_CDN_BASE：生产打包后 JS/CSS/图片等静态资源带上 CDN 边缘节点前缀，
 *   用户就近取静态资源，不回源应用站点；动态接口 /api/** 仍直连后端。
 * - manualChunks 按依赖类型拆包：框架、组件库、图表、WebSocket 各自独立 chunk，
 *   配合内容 hash 实现长效缓存，单个 chunk 变化不影响其它 chunk 命中缓存。
 */
export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  const apiTarget = env.VITE_API_TARGET

  return {
    plugins: [vue()],
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url))
      }
    },
    base: env.VITE_CDN_BASE || '/',
    server: {
      port: 5173,
      host: '0.0.0.0',
      proxy: {
        '/api': {
          target: apiTarget,
          changeOrigin: true
        },
        '/files': {
          target: apiTarget,
          changeOrigin: true
        },
        // WebSocket(STOMP) 端点：/ws 转发到后端，ws:true 允许协议升级
        '/ws': {
          target: apiTarget,
          changeOrigin: true,
          ws: true
        }
      }
    },
    build: {
      outDir: 'dist',
      sourcemap: false,
      chunkSizeWarningLimit: 1600,
      rollupOptions: {
        output: {
          // 静态资源按目录 + 内容 hash 输出，便于 CDN 长效缓存与失效
          entryFileNames: 'static/js/[name]-[hash].js',
          chunkFileNames: 'static/js/[name]-[hash].js',
          assetFileNames: 'static/[ext]/[name]-[hash].[ext]',
          manualChunks(id: string) {
            if (!id.includes('node_modules')) return
            if (id.includes('echarts')) return 'vendor-echarts'
            if (id.includes('element-plus') || id.includes('@element-plus')) return 'vendor-element'
            if (id.includes('stompjs') || id.includes('sockjs')) return 'vendor-ws'
            if (id.includes('vue') || id.includes('pinia') || id.includes('vue-router')) return 'vendor-vue'
            return 'vendor'
          }
        }
      }
    }
  }
})
