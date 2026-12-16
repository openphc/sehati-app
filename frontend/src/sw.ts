// Sehati service worker: shows each Web Push as a system notification and opens the notice on click.
// No precache and no offline cache: the inbox is online only (decided 2026-12-16).
declare let self: ServiceWorkerGlobalScope

/** The push payload the backend sends (PushSender). */
interface NoticePush { title?: string; body?: string; notificationId?: string; url?: string }

self.addEventListener('install', () => {
  void self.skipWaiting()
})

self.addEventListener('activate', (event) => {
  event.waitUntil(self.clients.claim())
})

self.addEventListener('push', (event) => {
  let data: NoticePush = {}
  try {
    data = (event.data?.json() as NoticePush | undefined) ?? {}
  } catch {
    data = { body: event.data?.text() }
  }
  const url = data.url || '/'
  event.waitUntil((async () => {
    await self.registration.showNotification(data.title || 'Sehati', {
      body: data.body || '',
      icon: '/icons/icon-192.png',
      badge: '/icons/badge-96.png',
      tag: data.notificationId,
      data: { url },
    })
    // An open inbox refreshes at once instead of waiting for its 5 s poll.
    const windows = await self.clients.matchAll({ type: 'window', includeUncontrolled: true })
    for (const w of windows) w.postMessage({ type: 'sehati-notice', notificationId: data.notificationId })
  })())
})

self.addEventListener('notificationclick', (event) => {
  event.notification.close()
  const path = ((event.notification.data as { url?: string } | null)?.url) || '/'
  const url = new URL(path, self.location.origin).href
  event.waitUntil((async () => {
    const windows = await self.clients.matchAll({ type: 'window', includeUncontrolled: true })
    const open = windows.find((w) => new URL(w.url).origin === self.location.origin)
    if (open) {
      await open.focus()
      open.postMessage({ type: 'sehati-open', url: path })
      return
    }
    await self.clients.openWindow(url)
  })())
})

export {}
