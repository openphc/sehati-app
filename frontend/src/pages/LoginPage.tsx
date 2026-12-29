import { useState, type FormEvent } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { useLocation, useNavigate, useSearchParams } from 'react-router'
import { api } from '../api'
import { syncSubscription } from '../push'

/** The last mobile number or patient ID signed in with on this phone: typed once, then remembered. */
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
  const [login, setLogin] = useState(() => rememberedId(params.get('upid')))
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
      await api.login(login.trim(), pin)
      try {
        localStorage.setItem(LAST_ID, login.trim())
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
          <label htmlFor="login">Mobile number or patient ID<span className="req" aria-hidden="true"> *</span></label>
          <input id="login" name="login" value={login} onChange={(e) => setLogin(e.target.value)} autoFocus={!login}
                 autoComplete="username" autoCapitalize="none" spellCheck={false}
                 required aria-required="true" aria-describedby="login-hint"
                 pattern="[A-Za-z0-9+\-\s\(\).]+" maxLength={50}
                 title="A mobile number, or a patient ID (letters, digits and '-')" />
          <span id="login-hint" className="hint">The mobile number on your PHC record, or your patient ID. This phone remembers it.</span>
        </div>
        <div className="field">
          <label htmlFor="pin">PIN<span className="req" aria-hidden="true"> *</span></label>
          <input id="pin" type="password" autoFocus={!!login} inputMode="numeric" pattern="[0-9]{4}" minLength={4} maxLength={4} value={pin}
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
