import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';
import tailwindcss from '@tailwindcss/vite';
import { VitePWA } from 'vite-plugin-pwa';
import path from 'node:path';

export default defineConfig({
  publicDir: path.resolve(__dirname, '../public'),
  resolve: {
    alias: {
      '@': path.resolve(__dirname, './src'),
      '@shared': path.resolve(__dirname, '../public'),
    },
  },
  server: {
    fs: {
      allow: [path.resolve(__dirname, '..')],
    },
  },
  plugins: [
    react(),
    tailwindcss(),
    VitePWA({
      registerType: 'autoUpdate',
      manifest: {
        name: 'SinoDrill 文言精练',
        short_name: '文言精练',
        description: '初高中一体化百词斩式文言文学习与字源图谱客户端',
        theme_color: '#F7F3EA',
        background_color: '#F7F3EA',
        display: 'standalone',
        lang: 'zh-CN',
        icons: [
          {
            src: "data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 192 192'%3E%3Crect width='192' height='192' rx='36' fill='%239E2A22'/%3E%3Ctext x='96' y='126' text-anchor='middle' font-size='108' font-family='serif' fill='%23FFFDF8'%3E%E6%96%87%3C/text%3E%3C/svg%3E",
            sizes: '192x192',
            type: 'image/svg+xml',
            purpose: 'any',
          },
        ],
      },
      workbox: {
        globPatterns: [
          '**/*.{js,css,html,svg,png,woff2}',
          'packs/core-exam-v1/*.json',
          'packs/registry.json',
          'schema/fsrs_config.json',
          'design/tokens.json',
        ],
        maximumFileSizeToCacheInBytes: 8 * 1024 * 1024,
      },
    }),
  ],
});
