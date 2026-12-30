import { defineConfig } from 'vite';
import vue from '@vitejs/plugin-vue';

export default defineConfig({
  plugins: [vue()],
  base: '/app/',
  server: {host: '127.0.0.1', proxy: {'/api': 'http://127.0.0.1:8080', '/login': 'http://127.0.0.1:8080', '/logout': 'http://127.0.0.1:8080', '/media': 'http://127.0.0.1:8080'}}
});
