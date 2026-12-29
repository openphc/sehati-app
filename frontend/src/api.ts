// Client for the Sehati REST API (same origin, session cookie, under the base path). Errors arrive as RFC 9457
// problem+json.
import { withBase } from './base'

/** A patient on the signed-in account (a mobile number can be a whole family's). */
export interface Profile { nationalId: string; displayName: string; unread: number }

/** The patient being viewed. chosen: false right after signing in to an account of several, until one is picked. */
export interface Me {
  nationalId: string; givenName: string | null; familyName: string | null; displayName: string; phone: string | null
  unread: number; profiles: Profile[]; chosen: boolean
}

/** SENT: Raqeem has it; FAILED: can be sent again; NOT_SENT: booking to Raqeem is switched off (kept in Sehati). */
export type BookingStatus = 'SENT' | 'FAILED' | 'NOT_SENT'

/** What Raqeem booked: status booked, checked-in, fulfilled, cancelled or noshow. */
export interface Appointment {
  id: string; status: string | null; start: string | null; end: string | null
  practitioner: string | null; location: string | null
}

export interface Booking {
  id: string; preferredDate: string; facilityId: string | null; status: BookingStatus; attempts: number
  httpStatus: number | null
  /** Raqeem's refusal code (no_slot, already_booked, ...) or Sehati's own (switched_off, unreachable, refused) */
  outcome: string | null
  /** what to tell the patient about the outcome */
  message: string | null
  sentAt: string | null; updatedAt: string
  /** the site's time zone: the appointment's time is shown in it */
  zone: string
  appointment: Appointment | null
}

/** A facility the visit can be booked at (only those Raqeem lists); preselected: the only one. */
export interface Facility { id: string; name: string; preselected: boolean }

export type Severity = 'low' | 'medium' | 'high' | 'critical' | string

export interface Notice {
  id: string; title: string; body: string; category: string | null; severity: Severity | null; priority: string | null
  actionId: string | null; stepId: string | null; slaStatus: string | null
  authoredOn: string | null; receivedAt: string; readAt: string | null
  /** the referral (Raqeem ServiceRequest id) the notice is about */
  referralId: string | null
  /** the notice has a "Book appointment" button (a referral notice about a referral Raqeem knows) */
  bookable: boolean
  /** why a referral notice has no button */
  notBookableReason: string | null
  /** the days a booking can ask for (YYYY-MM-DD), when bookable */
  bookingFrom: string | null; bookingTo: string | null
  booking: Booking | null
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
  const res = await fetch(withBase(url), { method, headers, body: payload, credentials: 'same-origin' })
  if (!res.ok) {
    let detail = res.statusText
    try {
      const problem = await res.json()
      detail = problem.detail ?? problem.title ?? detail
      // malformed sign-in: errors = [{field, message}] (SecurityConfig.SignInFormatFilter)
      if (Array.isArray(problem.errors) && problem.errors.length) {
        const labels: Record<string, string> = { login: 'Mobile number or patient ID', pin: 'PIN' }
        detail = problem.errors
          .map((e: { field?: string; message?: string }) => `${labels[e.field ?? ''] ?? e.field} ${e.message}`)
          .join('; ')
      }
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
  /** login: a mobile number or a patient ID (UPID) */
  login: (login: string, pin: string) => request<void>('POST', '/api/login', { login, pin }, true),
  logout: () => request<void>('POST', '/api/logout'),
  me: () => request<Me>('GET', '/api/me'),
  selectProfile: (nationalId: string) => request<Me>('POST', `/api/profiles/${enc(nationalId)}/select`),
  notifications: () => request<Notice[]>('GET', '/api/notifications'),
  notice: (id: string) => request<Notice>('GET', `/api/notifications/${enc(id)}`),
  markAllRead: () => request<{ marked: number }>('POST', '/api/notifications/read-all'),
  markRead: (id: string) => request<Notice>('POST', `/api/notifications/${enc(id)}/read`),
  book: (id: string, preferredDate: string, facilityId: string | null) =>
    request<Notice>('POST', `/api/notifications/${enc(id)}/booking`, { preferredDate, facilityId }),
  facilities: () => request<Facility[]>('GET', '/api/facilities'),
  publicKey: () => request<PublicKey>('GET', '/api/push/public-key'),
  subscribe: (subscription: PushSubscriptionJSON) => request<void>('POST', '/api/push/subscription', subscription),
  unsubscribe: (endpoint: string) => request<void>('DELETE', '/api/push/subscription', { endpoint }),
}
