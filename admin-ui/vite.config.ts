import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

export default defineConfig({
  plugins: [react()],
  base: '/admin/',
  server: {
    port: 3000,
    proxy: {
      '/api': 'http://localhost:8090',
      '/internal': 'http://localhost:8090',
      '/auth': 'http://localhost:8090',
      '/oauth2': 'http://localhost:8090',
      '/login': 'http://localhost:8090'
    }
  }
})
