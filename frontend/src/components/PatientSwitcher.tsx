import { useState } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { useNavigate } from 'react-router'
import type { Me } from '../api'
import { selectProfile } from '../profiles'

/** The top bar's patient: a dropdown when the account has several (a family on one mobile number), else the name. */
export function PatientSwitcher({ me }: { me: Me }) {
  const qc = useQueryClient()
  const navigate = useNavigate()
  const [busy, setBusy] = useState(false)

  if (me.profiles.length < 2) return <span>{me.displayName}</span>

  const change = async (nationalId: string) => {
    if (nationalId === me.nationalId) return
    setBusy(true)
    try {
      await selectProfile(qc, nationalId)
      navigate('/')   // back to the inbox: a notice open on screen is the other patient's
    } catch {
      await qc.invalidateQueries({ queryKey: ['me'] })
    } finally {
      setBusy(false)
    }
  }

  return (
    <label className="switcher">
      <span className="sr-only">Viewing</span>
      <select value={me.nationalId} disabled={busy} onChange={(e) => void change(e.target.value)}>
        {me.profiles.map((p) => (
          <option key={p.nationalId} value={p.nationalId}>
            {p.displayName}{p.unread > 0 && p.nationalId !== me.nationalId ? ` (${p.unread} new)` : ''}
          </option>
        ))}
      </select>
    </label>
  )
}
