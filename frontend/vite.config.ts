import { readFileSync } from 'node:fs'
import { join } from 'node:path'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

const target = process.env.VEDU_API_TARGET ?? 'https://localhost'
if (new URL(target).protocol !== 'https:') throw new Error('VEDU_API_TARGET must use HTTPS')

const tlsDir = process.env.VEDU_TLS_DIR
const https = tlsDir ? {
  key: readFileSync(join(tlsDir, 'key.pem')),
  cert: readFileSync(join(tlsDir, 'cert.pem')),
} : undefined
const proxy = { '/api': { target, changeOrigin: true } }
const server = { https, proxy, host: 'localhost', port: 5173, strictPort: true }

export default defineConfig({ plugins: [react()], server, preview: server })
