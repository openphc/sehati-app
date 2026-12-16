import { useState, type FormEvent } from 'react'
import { useQueryClient } from '@tanstack/react-query'
import { useLocation, useNavigate } from 'react-router'
import { api } from '../api'
import { syncSubscription } from '../push'

export function LoginPage() {
  const [nationalId, setNationalId] = useState('')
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
        <label>National ID
          <input value={nationalId} onChange={(e) => setNationalId(e.target.value)} autoFocus autoComplete="username"
                 autoCapitalize="characters" placeholder="NID-SA-1001" required />
        </label>
        <label>PIN
          <input type="password" inputMode="numeric" pattern="[0-9]*" maxLength={4} value={pin}
                 onChange={(e) => setPin(e.target.value)} autoComplete="current-password" required />
        </label>
        {error && <p className="error">{error}</p>}
        <button type="submit" disabled={busy}>{busy ? 'Signing in…' : 'Sign in'}</button>
        <p className="muted small">Demo: NID-SA-1001 … NID-SA-1005, PIN 1234</p>
      </form>
    </div>
  )
}
