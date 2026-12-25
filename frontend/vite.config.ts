import { defineConfig } from 'vite';
import vue from '@vitejs/plugin-vue';
import { buildMode } from './buildModes';

export default defineConfig(({ mode }) => {
  const selected = buildMode(mode);
  return {
    plugins: [vue(), {
      name: 'explicit-archive-build-mode',
      transformIndexHtml: {
        order: 'pre',
        handler: (html: string) => html
          .replace('/src/main.ts', selected.entry)
          .replace('%ARCHIVE_TITLE%', selected.demo ? '简章 · 示例预览' : '简章 · 私人人生档案')
          .replace('%ARCHIVE_DESCRIPTION%', selected.demo ? '仅使用虚构内容的内存示例，刷新后重置。' : '属于自己的人生阶段、经历、感受与感悟。')
          .replace('%ARCHIVE_MODE%', selected.demo ? 'demo' : 'production')
          .replace('%ARCHIVE_NOSCRIPT%', selected.demo ? '示例预览需要 JavaScript。' : '简章的新界面需要 JavaScript。你仍可以使用<a href="/login?basic=1">兼容入口</a>登录和保存档案。')
          .replace('<!--DEMO_STYLES-->', selected.demo ? '<link rel="stylesheet" href="/home.css">' : '')
      }
    }],
    base: selected.base,
    build: {outDir: selected.outDir, emptyOutDir: true},
    server: {host: '127.0.0.1', proxy: {'/api': 'http://127.0.0.1:8080', '/login': 'http://127.0.0.1:8080', '/logout': 'http://127.0.0.1:8080', '/media': 'http://127.0.0.1:8080'}}
  };
});
