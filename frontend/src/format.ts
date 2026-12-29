// The UI shows Asia/Riyadh local time; the API speaks UTC ISO-8601.
const dateTime = new Intl.DateTimeFormat('en-GB', {
  timeZone: 'Asia/Riyadh', weekday: 'short', day: '2-digit', month: 'short', hour: '2-digit', minute: '2-digit',
})

export const fmtDateTime = (iso: string | null | undefined) => (iso ? dateTime.format(new Date(iso)) : '—')

/** A time in the site's time zone (the booking zone the server sends, e.g. Asia/Kolkata): "Tue 29 Dec, 09:00". */
export function fmtInZone(iso: string, zone: string): string {
  try {
    return new Intl.DateTimeFormat('en-GB', {
      timeZone: zone, weekday: 'short', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit',
    }).format(new Date(iso))
  } catch {
    return fmtDateTime(iso)   // a zone this browser does not know
  }
}

/** "just now", "5 min ago", "3 h ago", "yesterday", else the Riyadh date. */
export function relativeTime(iso: string, now = Date.now()): string {
  const secs = Math.max(0, Math.round((now - new Date(iso).getTime()) / 1000))
  if (secs < 45) return 'just now'
  const mins = Math.round(secs / 60)
  if (mins < 60) return `${mins} min ago`
  const hours = Math.round(mins / 60)
  if (hours < 24) return `${hours} h ago`
  if (hours < 48) return 'yesterday'
  return fmtDateTime(iso)
}

const SEVERITY_LABEL: Record<string, string> = { critical: 'Urgent', high: 'Important', medium: 'Notice', low: 'Info' }
export const severityClass = (s: string | null) => (s && s in SEVERITY_LABEL ? s : 'medium')
export const severityLabel = (s: string | null) => SEVERITY_LABEL[severityClass(s)]

const CATEGORY_LABEL: Record<string, string> = { notification: 'Notification', reminder: 'Reminder', alert: 'Alert' }
export const categoryLabel = (c: string | null) => (c ? CATEGORY_LABEL[c] ?? c : 'Notice')
