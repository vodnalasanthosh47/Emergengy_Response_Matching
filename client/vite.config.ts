/// <reference types="vitest/config" />
import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';

// In production the client's nginx (nginx.conf) proxies these paths to the services. In
// development the Vite server plays that role, so the app always calls its own origin with
// relative URLs.
const resourceService = process.env.RESOURCE_SERVICE_URL ?? 'http://localhost:8082';
const requestService = process.env.REQUEST_SERVICE_URL ?? 'http://localhost:8083';
const notificationService = process.env.NOTIFICATION_SERVICE_URL ?? 'http://localhost:8085';

export default defineConfig({
  plugins: [react(), tailwindcss()],
  server: {
    port: 5173,
    proxy: {
      '/auth': resourceService,
      '/me': resourceService,
      '/resources': resourceService,
      '/catalogue': resourceService,
      '/requests': requestService,
      '/tasks': requestService,
      '/handovers': requestService,
      '/events': notificationService,
      '/tracking': { target: notificationService, ws: true },
    },
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    css: false,
    // The UI tests click through whole screens; on a busy CI machine (the pipeline runs the Java
    // and Go tests alongside) some take longer than vitest's 5 s default.
    testTimeout: 30_000,
    // npm run test:coverage → coverage/lcov.info, which SonarQube reads
    coverage: {
      provider: 'v8',
      reporter: ['text-summary', 'lcov'],
      include: ['src/**/*.{ts,tsx}'],
      exclude: ['src/**/*.test.{ts,tsx}', 'src/test/**', 'src/main.tsx'],
    },
  },
});
