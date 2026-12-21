// Minimal service worker: makes the app installable ("Add to Home screen").
// It never caches API responses, so orders, offers and tracking are always live.
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', event => event.waitUntil(self.clients.claim()));
self.addEventListener('fetch', () => { /* network only: let the browser handle every request */ });
