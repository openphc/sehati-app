// Client for the Sehati REST API (same origin, session cookie). Errors arrive as RFC 9457 problem+json.

export interface Me { nationalId: string; givenName: string | null; familyName: string | null; displayName: string; unread: number }

export type Severity = 'low' | 'medium' | 'high' | 'critical' | string

export interface Notice {
  id: string; title: string; body: string; category: string | null; severity: Severity | null; priority: string | null
  actionId: string | null; stepId: string | null; slaStatus: string | null
  authoredOn: string | null; receivedAt: string; readAt: string | null
}

export interface PublicKey { publicKey: string | null; enabled: boolean }

export class ApiError extends Error {
  constructor(public status: number, message: string) {
    super(message)
  }
}

async function request<T>(method: string, url: string, body?: unknown, form = false): Promise<T> {
  const headers: Record<string, string> = { Accept: 'application/json, application/problem+json' }
  let payload: BodyInit | undefined
  if (form && body) {
    headers['Content-Type'] = 'application/x-www-form-urlencoded'
    payload = new URLSearchParams(body as Record<string, string>)
  } else if (body !== undefined) {
    headers['Content-Type'] = 'application/json'
    payload = JSON.stringify(body)
  }
  const res = await fetch(url, { method, headers, body: payload, credentials: 'same-origin' })
  if (!res.ok) {
    let detail = res.statusText
    try {
      const problem = await res.json()
      detail = problem.detail ?? problem.title ?? detail
    } catch {
      // not JSON
    }
    throw new ApiError(res.status, detail)
  }
  if (res.status === 204) return undefined as T
  return (await res.json()) as T
}

const enc = encodeURIComponent

export const api = {
  login: (nationalId: string, pin: string) => request<void>('POST', '/api/login', { nationalId, pin }, true),
  logout: () => request<void>('POST', '/api/logout'),
  me: () => request<Me>('GET', '/api/me'),
  notifications: () => request<Notice[]>('GET', '/api/notifications'),
  notice: (id: string) => request<Notice>('GET', `/api/notifications/${enc(id)}`),
  markRead: (id: string) => request<Notice>('POST', `/api/notifications/${enc(id)}/read`),
  publicKey: () => request<PublicKey>('GET', '/api/push/public-key'),
  subscribe: (subscription: PushSubscriptionJSON) => request<void>('POST', '/api/push/subscription', subscription),
  unsubscribe: (endpoint: string) => request<void>('DELETE', '/api/push/subscription', { endpoint }),
}
