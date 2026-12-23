// Web Push in the browser: service worker registration and the patient's push subscription.
import { api } from './api'
import { BASE_PATH, withBase } from './base'

export type PushState =
  | 'unsupported' // no service worker / Push API (for example iOS Safari outside an installed PWA)
  | 'insecure'    // not a secure context: open https://<laptop IP>:8443 on a phone
  | 'server-off'  // the backend has no VAPID keys
  | 'denied'      // the user blocked notifications for this site
  | 'off'         // allowed or not asked yet, but not subscribed
  | 'on'

export async function registerServiceWorker(): Promise<void> {
  if (!('serviceWorker' in navigator) || !window.isSecureContext) return
  try {
    // In development vite-plugin-pwa serves the worker as an ES module (devOptions).
    // Under the base path: /sw.js with scope / locally, /sehati/sw.js with scope /sehati/ on a shared host.
    await navigator.serviceWorker.register(import.meta.env.DEV ? '/dev-sw.js?dev-sw' : withBase('sw.js'),
      { scope: import.meta.env.DEV ? '/' : BASE_PATH, type: import.meta.env.DEV ? 'module' : 'classic' })
  } catch (e) {
    console.warn('Service worker not registered', e)
  }
}

function supported(): boolean {
  return 'serviceWorker' in navigator && 'PushManager' in window && 'Notification' in window
}

async function currentSubscription(): Promise<PushSubscription | null> {
  const reg = await navigator.serviceWorker.ready
  return reg.pushManager.getSubscription()
}

export async function pushState(): Promise<PushState> {
  if (!window.isSecureContext) return 'insecure'
  if (!supported()) return 'unsupported'
  if (Notification.permission === 'denied') return 'denied'
  const key = await api.publicKey()
  if (!key.enabled || !key.publicKey) return 'server-off'
  if (Notification.permission !== 'granted') return 'off'
  return (await currentSubscription()) ? 'on' : 'off'
}

/** Re-sends an existing subscription after sign-in, so this browser now gets the signed-in patient's pushes. */
export async function syncSubscription(): Promise<void> {
  if (!window.isSecureContext || !supported() || Notification.permission !== 'granted') return
  const sub = await currentSubscription()
  if (sub) await api.subscribe(sub.toJSON())
}

/** Asks for permission (must run from a click), subscribes with the VAPID key and stores the subscription. */
export async function enablePush(): Promise<PushState> {
  if (!window.isSecureContext) return 'insecure'
  if (!supported()) return 'unsupported'
  const permission = await Notification.requestPermission()
  if (permission !== 'granted') return permission === 'denied' ? 'denied' : 'off'
  const key = await api.publicKey()
  if (!key.enabled || !key.publicKey) return 'server-off'
  const reg = await navigator.serviceWorker.ready
  let sub = await reg.pushManager.getSubscription()
  if (sub && !sameKey(sub, key.publicKey)) {
    await sub.unsubscribe()   // VAPID keys changed (new .env): the old subscription cannot be used
    sub = null
  }
  sub ??= await reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: base64UrlToBytes(key.publicKey) })
  await api.subscribe(sub.toJSON())
  return 'on'
}

/** At sign-out: this browser stops getting the patient's pushes (the browser subscription is kept). */
export async function detachPush(): Promise<void> {
  if (!window.isSecureContext || !supported()) return
  const sub = await currentSubscription().catch(() => null)
  if (sub) await api.unsubscribe(sub.endpoint).catch(() => undefined)
}

function sameKey(sub: PushSubscription, publicKey: string): boolean {
  const current = sub.options.applicationServerKey
  if (!current) return true
  const a = new Uint8Array(current)
  const b = base64UrlToBytes(publicKey)
  return a.length === b.length && a.every((v, i) => v === b[i])
}

function base64UrlToBytes(value: string): Uint8Array<ArrayBuffer> {
  const padded = value.replace(/-/g, '+').replace(/_/g, '/') + '='.repeat((4 - (value.length % 4)) % 4)
  const raw = atob(padded)
  const out = new Uint8Array(new ArrayBuffer(raw.length))
  for (let i = 0; i < raw.length; i++) out[i] = raw.charCodeAt(i)
  return out
}
