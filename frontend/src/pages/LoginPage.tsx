import { useState, type FormEvent } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { useLocation, useNavigate, useSearchParams } from 'react-router'
import { api } from '../api'
import { syncSubscription } from '../push'

/** The last patient ID signed in on this phone: a UPID is long, so it is typed once and then remembered. */
const LAST_ID = 'sehati.patientId'

function rememberedId(param: string | null): string {
  try {
    return param ?? localStorage.getItem(LAST_ID) ?? ''
  } catch {
    return param ?? ''
  }
}

export function LoginPage() {
  const [params] = useSearchParams()
  const [nationalId, setNationalId] = useState(() => rememberedId(params.get('upid')))
  const [pin, setPin] = useState('')
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const qc = useQueryClient()
  const navigate = useNavigate()
  const from = (useLocation().state as { from?: string } | null)?.from

  const submit = async (e: FormEvent) => {
    e.preventDefault()
    setError(null)
    setBusy(true)
    try {
      await api.login(nationalId.trim(), pin)
      try {
        localStorage.setItem(LAST_ID, nationalId.trim())
      } catch {
        // private mode: nothing to remember
      }
      await syncSubscription().catch(() => undefined)
      await qc.invalidateQueries({ queryKey: ['me'] })
      navigate(from && from.startsWith('/notices/') ? from : '/', { replace: true })
    } catch (err) {
      setError((err as Error).message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="center pad">
      <form className="card login" onSubmit={submit}>
        <div className="logo" aria-hidden>+</div>
        <h1>Sehati</h1>
        <p className="muted">Your care notices in one place</p>
        <p className="legend"><span className="req" aria-hidden="true">*</span> required</p>
        <div className="field">
          <label htmlFor="nid">Patient ID (UPID)<span className="req" aria-hidden="true"> *</span></label>
          <input id="nid" value={nationalId} onChange={(e) => setNationalId(e.target.value)} autoFocus={!nationalId}
                 autoComplete="username" autoCapitalize="none" spellCheck={false}
                 required aria-required="true" aria-describedby="nid-hint"
                 pattern="\s*[A-Za-z0-9\-]+\s*" maxLength={50} title="Letters, digits and '-' only" />
          <span id="nid-hint" className="hint">The patient ID on your PHC record. This phone remembers it.</span>
        </div>
        <div className="field">
          <label htmlFor="pin">PIN<span className="req" aria-hidden="true"> *</span></label>
          <input id="pin" type="password" autoFocus={!!nationalId} inputMode="numeric" pattern="[0-9]{4}" minLength={4} maxLength={4} value={pin}
                 onChange={(e) => setPin(e.target.value)} autoComplete="current-password" required aria-required="true"
                 aria-describedby="pin-hint" title="Exactly 4 digits" />
          <span id="pin-hint" className="hint">Exactly 4 digits</span>
        </div>
        {error && <p className="error">{error}</p>}
        <button type="submit" disabled={busy}>{busy ? 'Signing in…' : 'Sign in'}</button>
        <p className="muted small">Demo: every patient's PIN is 1234</p>
      </form>
    </div>
  )
}
