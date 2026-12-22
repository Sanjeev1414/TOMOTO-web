import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

// The live backend. The separately deployed mobile app calls it unless VITE_API_BASE says otherwise.
const DEFAULT_LIVE_API = 'https://tomoto.onrender.com';

// npm run build      -> writes into Spring Boot's static folder (same origin as the API, no base URL needed)
// npm run build:app  -> mobile app for its own host: uses VITE_API_BASE, or the live backend by default
// npm run web / app  -> dev servers that proxy /api to the backend on :8080
export default defineConfig(({ command, mode }) => {
  const standaloneApp = command === 'build' && mode === 'phone';
  // Ignore blank or malformed values (e.g. a stray space typed into the hosting dashboard).
  const configured = (process.env.VITE_API_BASE || '').trim();
  const valid = /^https?:\/\/[^\s/]+/.test(configured) ? configured.replace(/\/+$/, '') : '';
  const apiBase = valid || (standaloneApp ? DEFAULT_LIVE_API : '');
  return {
    plugins: [react()],
    define: { 'import.meta.env.VITE_API_BASE': JSON.stringify(apiBase) },
    build: { outDir: '../src/main/resources/static', emptyOutDir: true },
    server: { proxy: { '/api': 'http://localhost:8080', '/health': 'http://localhost:8080' } },
  };
});
