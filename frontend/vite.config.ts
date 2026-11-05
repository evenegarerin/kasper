/// <reference types="vitest/config" />
import { rm } from 'node:fs/promises';
import { resolve } from 'node:path';
import { defineConfig, type Plugin } from 'vite';
import react from '@vitejs/plugin-react';

const backend = 'http://localhost:8080';

/**
 * Vite copies everything in public/ into dist/, including the MSW service worker that only the dev
 * server needs. Remove it from production builds so no mock code ships.
 */
function stripMockServiceWorker(): Plugin {
  let outDir = 'dist';
  return {
    name: 'kasper:strip-mock-service-worker',
    apply: 'build',
    configResolved(resolved) {
      outDir = resolve(resolved.root, resolved.build.outDir);
    },
    async closeBundle() {
      await rm(resolve(outDir, 'mockServiceWorker.js'), { force: true });
    },
  };
}

export default defineConfig({
  plugins: [react(), stripMockServiceWorker()],
  build: {
    // Never inline assets as data: URIs, so the production CSP can stay at font-src/img-src 'self'.
    assetsInlineLimit: 0,
  },
  server: {
    port: 5173,
    strictPort: true,
    proxy: {
      '/api': { target: backend, changeOrigin: false },
      '/hook': { target: backend, changeOrigin: false },
    },
  },
  test: {
    environment: 'jsdom',
    setupFiles: ['./src/test/setup.ts'],
    css: false,
    restoreMocks: true,
  },
});
