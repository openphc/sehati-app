import { useState, type FormEvent } from 'react'
import { useMutation, useQuery, useQueryClient } from '@tanstack/react-query'
import { api, type Booking, type Notice } from '../api'
import { fmtDateTime, fmtInZone } from '../format'

function fmtDate(iso: string): string {
  return new Date(`${iso}T00:00:00`).toLocaleDateString(undefined, { weekday: 'short', day: 'numeric', month: 'short', year: 'numeric' })
}

const APPOINTMENT_STATUS: Record<string, string> = {
  booked: 'Booked', 'checked-in': 'Checked in', fulfilled: 'Visit done', cancelled: 'Cancelled', noshow: 'Missed',
}

/** "Booked: Tue 29 Dec, 09:00 · Dr Sample Doctor · Sample PHC", once Raqeem's appointment is read back. */
function Booked({ booking }: { booking: Booking }) {
  const a = booking.appointment
  if (!a) {
    return (
      <section className="booking done" aria-live="polite">
        <h2>Booking received, confirming…</h2>
        <p>Your PHC has your booking for <strong>{fmtDate(booking.preferredDate)}</strong>. The time and doctor appear
          here once they confirm it.</p>
        <p className="muted small">Sent {fmtDateTime(booking.sentAt)}</p>
      </section>
    )
  }
  const label = APPOINTMENT_STATUS[a.status ?? 'booked'] ?? a.status
  const parts = [a.start ? fmtInZone(a.start, booking.zone) : fmtDate(booking.preferredDate), a.practitioner, a.location]
    .filter(Boolean)
  return (
    <section className={`booking done ${a.status === 'cancelled' || a.status === 'noshow' ? 'off' : ''}`} aria-live="polite">
      <h2>{label}: {parts.join(' · ')}</h2>
      {booking.outcome === 'already_booked' && <p className="muted small">This visit was already booked at your PHC.</p>}
      <p className="muted small">Booked {fmtDateTime(booking.sentAt)}</p>
    </section>
  )
}

/**
 * "Book appointment" on a referral notice: the patient picks a facility and a day (tomorrow to 14 days ahead), and
 * Sehati sends them straight to Raqeem, the PHC system, which books the earliest free slot that day. A refused or
 * unreachable Raqeem leaves the booking FAILED, with a plain reason, to be sent again.
 */
export function BookAppointment({ notice }: { notice: Notice }) {
  const booking = notice.booking
  const facilities = useQuery({ queryKey: ['facilities'], queryFn: api.facilities, staleTime: 5 * 60_000,
    enabled: booking?.status !== 'SENT' })
  const [date, setDate] = useState(booking?.preferredDate ?? '')
  const [picked, setPicked] = useState<string | null>(booking?.facilityId ?? null)
  const list = facilities.data ?? []
  // The patient's pick, else the one preselected (the only facility)
  const facility = picked ?? list.find((f) => f.preselected)?.id ?? ''
  const needFacility = list.length > 0
  const qc = useQueryClient()
  const book = useMutation({
    mutationFn: () => api.book(notice.id, date, facility || null),
    onSuccess: (n) => {
      qc.setQueryData(['notice', notice.id], n)
      void qc.invalidateQueries({ queryKey: ['notifications'] })
    },
  })

  if (booking?.status === 'SENT') return <Booked booking={booking} />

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
        <p className="error">{booking.message ?? 'Your PHC could not take the booking. Please try again.'}</p>
      )}
      <div className="field">
        <label htmlFor="book-facility">Facility{needFacility && <span className="req" aria-hidden="true"> *</span>}</label>
        {facilities.isPending ? <span className="muted small">Loading facilities…</span>
          : facilities.isError ? <span className="error small">{facilities.error.message}</span>
            : list.length === 0 ? <span className="muted small">No facility list from your PHC yet</span>
              : (
                <select id="book-facility" value={facility} required aria-required="true"
                        onChange={(e) => setPicked(e.target.value)}>
                  {!facility && <option value="" disabled>Pick a facility</option>}
                  {list.map((f) => <option key={f.id} value={f.id}>{f.name}</option>)}
                </select>
              )}
      </div>
      <div className="field">
        <label htmlFor="book-date">Day<span className="req" aria-hidden="true"> *</span></label>
        <input id="book-date" type="date" value={date} min={notice.bookingFrom ?? undefined}
               max={notice.bookingTo ?? undefined} required aria-required="true"
               aria-describedby="book-hint" onChange={(e) => setDate(e.target.value)} />
        <span id="book-hint" className="hint">From tomorrow to 14 days ahead. Your PHC books the earliest free time that day.</span>
      </div>
      {book.isError && <p className="error">{book.error.message}</p>}
      <button type="submit" disabled={book.isPending || !date || (needFacility && !facility)}>
        {book.isPending ? 'Sending…' : booking ? 'Send again' : 'Book appointment'}
      </button>
    </form>
  )
}
