// SPDX-License-Identifier: PolyForm-Noncommercial-1.0.0
// Copyright (c) 2026 Aryalleh (https://github.com/Aryalleh)
// Required Notice: keep this header in all copies. Noncommercial use only; see LICENSE and NOTICE. [id: b98f84d3-fbe7-4c75-8d01-e575aa4e64d4]
// shows the notifications and opens the app; pages are never cached
self.addEventListener('install', () => self.skipWaiting());
self.addEventListener('activate', (e) => e.waitUntil(self.clients.claim()));
self.addEventListener('push', (e) => {
  let m = {};
  try { m = e.data.json(); } catch { /* empty */ }
  const at = new Date().toLocaleTimeString('fa-IR', { hour: '2-digit', minute: '2-digit' });
  e.waitUntil(self.registration.showNotification(m.title || 'nsms', { body: `${m.body || ''}\n${at}`, tag: m.tag || 'nsms', renotify: true, icon: 'icon-192.png', requireInteraction: m.tag === 'call' }));
});
self.addEventListener('notificationclick', (e) => {
  e.notification.close();
  e.waitUntil((async () => {
    const all = await self.clients.matchAll({ type: 'window', includeUncontrolled: true });
    return all.length ? all[0].focus() : self.clients.openWindow('./');
  })());
});
