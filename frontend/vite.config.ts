import { readFileSync } from 'node:fs'
import { fileURLToPath, URL } from 'node:url'
import react from '@vitejs/plugin-react'
import { defineConfig, loadEnv } from 'vite'

const readDeployedContentSecurityPolicy = (): string => {
  const caddyfile = readFileSync(new URL('./Caddyfile', import.meta.url), 'utf8')
  const policy = /Content-Security-Policy "([^"]+)"/.exec(caddyfile)?.[1]
  if (!policy) throw new Error('The Caddyfile has no Content-Security-Policy.')
  return policy.replace(/\s+/g, ' ')
}

export default defineConfig(({ mode, isPreview }) => {
  const env = loadEnv(mode, process.cwd(), '')
  const devHost = env.VITE_DEV_HOST ?? 'localhost'
  const devPort = Number(env.VITE_DEV_PORT ?? 3000)
  const backendTarget = env.VITE_DEV_BACKEND_TARGET ?? 'http://localhost:8080'
  const hmrPort = env.VITE_HMR_PORT ? Number(env.VITE_HMR_PORT) : devPort
  const hmrHost = env.VITE_HMR_HOST ?? devHost
  const hmrProtocol = (env.VITE_HMR_PROTOCOL ?? 'ws') === 'wss' ? 'wss' : 'ws'

  return {
    plugins: [react()],
    server: {
      host: devHost,
      port: devPort,
      fs: {
        allow: ['..'],
      },
      hmr: {
        overlay: false,
        protocol: hmrProtocol,
        host: hmrHost,
        port: hmrPort,
      },
      proxy: {
        '/api': {
          target: backendTarget,
          changeOrigin: true,
          secure: false,
        },
      },
    },
    preview: {
      host: devHost,
      port: devPort,
      // The browser tests run against this server, so they fail on anything the deployed site blocks.
      headers: isPreview
        ? { 'Content-Security-Policy': readDeployedContentSecurityPolicy() }
        : undefined,
    },
    resolve: {
      alias: {
        '@': fileURLToPath(new URL('./src', import.meta.url)),
      },
      extensions: ['.js', '.json', '.jsx', '.mjs', '.ts', '.tsx'],
    },
    build: {
      target: 'esnext',
      rollupOptions: {},
    },
    css: {
      preprocessorOptions: {
        scss: {
          silenceDeprecations: ['color-functions', 'global-builtin', 'import'],
        },
      },
    },
  }
})
