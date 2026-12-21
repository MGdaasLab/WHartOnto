import { defineConfig } from 'vitest/config';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  test: {
    environment: 'jsdom',
    setupFiles: './src/test/setup.ts',
    globals: false,
    testTimeout: 20_000,
    exclude: ['node_modules/**', 'dist/**', 'tests/e2e/**']
  },
  server: {
    port: 5173,
    proxy: {
      '/api': 'http://localhost:8080',
      '/actuator': 'http://localhost:8080',
      // 内置 OAuth2 授权服务器(WHONTO-103):授权/令牌/发现端点直连 API
      '/oauth2': 'http://localhost:8080',
      '/connect': 'http://localhost:8080',
      '/.well-known': 'http://localhost:8080'
    }
  }
});
