import { useState, type FormEvent } from 'react'
import { useMutation, useQueryClient } from '@tanstack/react-query'
import { api, type Notice } from '../api'
import { fmtDateTime } from '../format'

/** Today and one year ahead as YYYY-MM-DD in the phone's time zone (the server checks the same range). */
function isoDate(d: Date): string {
  const local = new Date(d.getTime() - d.getTimezoneOffset() * 60000)
  return local.toISOString().slice(0, 10)
}

function fmtDate(iso: string): string {
  return new Date(`${iso}T00:00:00`).toLocaleDateString(undefined, { weekday: 'short', day: 'numeric', month: 'short', year: 'numeric' })
}

/**
 * "Book appointment" on a referral notice: the patient picks a preferred date and Sehati sends it straight to Raqeem,
 * the PHC system. A refused or unreachable Raqeem leaves the booking FAILED, to be sent again.
 */
export function BookAppointment({ notice }: { notice: Notice }) {
  const booking = notice.booking
  const today = new Date()
  const min = isoDate(today)
  const max = isoDate(new Date(today.getFullYear() + 1, today.getMonth(), today.getDate()))
  const [date, setDate] = useState(booking?.preferredDate ?? '')
  const qc = useQueryClient()
  const book = useMutation({
    mutationFn: () => api.book(notice.id, date),
    onSuccess: (n) => {
      qc.setQueryData(['notice', notice.id], n)
      void qc.invalidateQueries({ queryKey: ['notifications'] })
    },
  })

  if (booking?.status === 'SENT') {
    return (
      <section className="booking done" aria-live="polite">
        <h2>Appointment requested</h2>
        <p>Your PHC has your request for <strong>{fmtDate(booking.preferredDate)}</strong>. They will confirm the time.</p>
        <p className="muted small">Sent {fmtDateTime(booking.sentAt)}</p>
      </section>
    )
  }

  const submit = (e: FormEvent) => {
    e.preventDefault()
    book.mutate()
  }

  return (
    <form className="booking" onSubmit={submit}>
      <h2>Book PHC appointment</h2>
      {booking?.status === 'NOT_SENT' && (
        <p className="note">Your request for <strong>{fmtDate(booking.preferredDate)}</strong> is saved in Sehati.
          Booking with your PHC is not switched on yet; send it again later.</p>
      )}
      {booking?.status === 'FAILED' && (
        <p className="error">Your PHC could not take the request for {fmtDate(booking.preferredDate)}
          {booking.httpStatus ? ` (error ${booking.httpStatus})` : ''}. Please try again.</p>
      )}
      <div className="field">
        <label htmlFor="book-date">Preferred date<span className="req" aria-hidden="true"> *</span></label>
        <input id="book-date" type="date" value={date} min={min} max={max} required aria-required="true"
               aria-describedby="book-hint" onChange={(e) => setDate(e.target.value)} />
        <span id="book-hint" className="hint">From today to one year ahead</span>
      </div>
      {book.isError && <p className="error">{book.error.message}</p>}
      <button type="submit" disabled={book.isPending || !date}>
        {book.isPending ? 'Sending…' : booking ? 'Send again' : 'Book appointment'}
      </button>
    </form>
  )
}
