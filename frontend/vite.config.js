import { defineConfig } from 'vite';
import preact from '@preact/preset-vite';

export default defineConfig({
  plugins: [preact()],
  server: {
    // En desarrollo, /api se reenvía al backend de Spring Boot: no hace falta CORS
    proxy: { '/api': process.env.API_PROXY ?? 'http://localhost:8080' },
  },
  preview: {
    proxy: { '/api': process.env.API_PROXY ?? 'http://localhost:8080' },
  },
  test: {
    environment: 'node',
    setupFiles: ['test/setup.js'],
  },
});
