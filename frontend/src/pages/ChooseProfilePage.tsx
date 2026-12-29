import { useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { useNavigate } from 'react-router'
import type { Me } from '../api'
import { selectProfile } from '../profiles'

/**
 * "Who are you viewing?": after signing in with a mobile number that several patients share (a family), the patient
 * picks whose notices to see. They can switch later from the top bar.
 */
export function ChooseProfilePage({ me }: { me: Me }) {
  const qc = useQueryClient()
  const navigate = useNavigate()
  const [busy, setBusy] = useState<string | null>(null)
  const [error, setError] = useState<string | null>(null)

  const choose = async (nationalId: string) => {
    setBusy(nationalId)
    setError(null)
    try {
      await selectProfile(qc, nationalId)
      navigate('/', { replace: true })
    } catch (err) {
      setError((err as Error).message)
    } finally {
      setBusy(null)
    }
  }

  return (
    <section className="card chooser">
      <h1>Who are you viewing?</h1>
      <p className="muted">This mobile number is on more than one patient's record. Pick whose notices to see; you can
        switch at any time from the top bar.</p>
      <ul className="profiles">
        {me.profiles.map((p) => (
          <li key={p.nationalId}>
            <button type="button" className="profile" disabled={busy !== null} onClick={() => void choose(p.nationalId)}>
              <span className="name">{p.displayName}</span>
              {p.unread > 0 && <span className="pill">{p.unread} new</span>}
              {busy === p.nationalId && <span className="small">Opening…</span>}
            </button>
          </li>
        ))}
      </ul>
      {error && <p className="error">{error}</p>}
    </section>
  )
}
