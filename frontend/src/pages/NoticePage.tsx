import { useEffect } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, useParams } from 'react-router'
import { api } from '../api'
import { categoryLabel, fmtDateTime, severityClass, severityLabel } from '../format'
import { BookAppointment } from '../components/BookAppointment'

/** One notice; opening it marks it read (read status stays in Sehati). */
export function NoticePage() {
  const { id = '' } = useParams()
  const qc = useQueryClient()
  const notice = useQuery({ queryKey: ['notice', id], queryFn: () => api.notice(id) })
  const read = useMutation({
    mutationFn: () => api.markRead(id),
    onSuccess: (n) => {
      qc.setQueryData(['notice', id], n)
      void qc.invalidateQueries({ queryKey: ['notifications'] })
      void qc.invalidateQueries({ queryKey: ['me'] })
    },
  })
  const { mutate } = read
  const unread = notice.data != null && !notice.data.readAt
  useEffect(() => {
    if (unread) mutate()
  }, [unread, mutate])

  if (notice.isPending) return <p className="muted">Loading…</p>
  if (notice.isError) {
    return (
      <div className="card">
        <p className="error">{notice.error.message}</p>
        <Link to="/">Back to the inbox</Link>
      </div>
    )
  }
  const n = notice.data
  return (
    <article className={`card detail sev-${severityClass(n.severity)}`}>
      <Link to="/" className="back">← Inbox</Link>
      <p className="meta">{categoryLabel(n.category)} · <span className="sev">{severityLabel(n.severity)}</span></p>
      <h1>{n.title}</h1>
      {n.body && n.body !== n.title && <p className="body">{n.body}</p>}
      <dl className="facts">
        <dt>Received</dt><dd>{fmtDateTime(n.receivedAt)}</dd>
        <dt>Read</dt><dd>{fmtDateTime(n.readAt)}</dd>
        {n.stepId && (<><dt>Care step</dt><dd>{n.stepId}</dd></>)}
      </dl>
      {n.bookable && <BookAppointment notice={n} />}
      {!n.bookable && n.notBookableReason && <p className="note booking-later">{n.notBookableReason}</p>}
    </article>
  )
}
