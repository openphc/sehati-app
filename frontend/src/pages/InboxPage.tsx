import { useEffect, useState } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link } from 'react-router'
import { api } from '../api'
import { categoryLabel, relativeTime, severityClass, severityLabel } from '../format'
import { EnableNotifications } from '../components/EnableNotifications'

/** The inbox: unread first, then newest; refetched every 5 s while open (AD-9). */
export function InboxPage() {
  const notices = useQuery({ queryKey: ['notifications'], queryFn: api.notifications, refetchInterval: 5000 })
  const [now, setNow] = useState(() => Date.now())
  useEffect(() => {
    const t = setInterval(() => setNow(Date.now()), 30000)
    return () => clearInterval(t)
  }, [])

  const unread = notices.data?.filter((n) => !n.readAt).length ?? 0
  const qc = useQueryClient()
  const readAll = useMutation({
    mutationFn: api.markAllRead,
    onSuccess: () => {
      void qc.invalidateQueries({ queryKey: ['notifications'] })
      void qc.invalidateQueries({ queryKey: ['me'] })
    },
  })

  return (
    <>
      <EnableNotifications />
      <div className="row between inbox-head">
        <h2>Inbox</h2>
        {(notices.data?.length ?? 0) > 0 && (
          <div className="row inbox-actions">
            {unread > 0 && <span className="pill">{unread} new</span>}
            <button type="button" className="link" disabled={unread === 0 || readAll.isPending}
                    title={unread === 0 ? 'All notices are read' : undefined} onClick={() => readAll.mutate()}>
              Mark all as read
            </button>
          </div>
        )}
      </div>
      {notices.isPending && <p className="muted">Loading…</p>}
      {notices.isError && <p className="error">Could not load your notices: {notices.error.message}</p>}
      {readAll.isError && <p className="error">Could not mark the notices read: {readAll.error.message}</p>}
      {notices.data?.length === 0 && (
        <div className="card empty muted">No notices yet. Referrals, results, medicines and reminders from your care team appear here.</div>
      )}
      <ul className="notices">
        {notices.data?.map((n) => (
          <li key={n.id}>
            <Link to={`/notices/${n.id}`} className={`notice sev-${severityClass(n.severity)} ${n.readAt ? 'read' : 'unread'}`}>
              <div className="row between">
                <span className="meta">
                  {!n.readAt && <span className="dot" aria-label="unread" />}
                  {categoryLabel(n.category)} · <span className="sev">{severityLabel(n.severity)}</span>
                </span>
                <time dateTime={n.receivedAt} className="muted small">{relativeTime(n.receivedAt, now)}</time>
              </div>
              <div className="title">{n.title}</div>
              {n.bookable && (
                <span className={`chip ${n.booking?.status === 'SENT' ? 'ok' : ''}`}>
                  {n.booking?.status !== 'SENT' ? 'Book appointment'
                    : n.booking.appointment ? 'Appointment booked' : 'Booking received'}
                </span>
              )}
              {n.body && n.body !== n.title && <div className="preview muted">{n.body}</div>}
            </Link>
          </li>
        ))}
      </ul>
    </>
  )
}
