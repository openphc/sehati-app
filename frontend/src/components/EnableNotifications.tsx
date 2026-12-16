import { useEffect, useState } from 'react'
import { enablePush, pushState, syncSubscription, type PushState } from '../push'

const HINT: Record<Exclude<PushState, 'on' | 'off'>, string> = {
  insecure: 'Notifications need a secure page. On a phone, open https://<laptop IP>:8443 after trusting the demo certificate.',
  unsupported: 'This browser cannot show notifications. On an iPhone, add Sehati to the Home Screen first. Your inbox still updates every few seconds.',
  'server-off': 'Notifications are not set up on the server. Your inbox still updates every few seconds.',
  denied: 'Notifications are blocked for this site. Allow them in the browser settings to get alerts.',
}

/** The "Enable notifications" card; hidden once push is on. */
export function EnableNotifications() {
  const [state, setState] = useState<PushState | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState<string | null>(null)

  useEffect(() => {
    let live = true
    pushState()
      .then(async (s) => {
        if (s === 'on') await syncSubscription().catch(() => undefined)
        if (live) setState(s)
      })
      .catch(() => live && setState('unsupported'))
    return () => { live = false }
  }, [])

  if (state === null || state === 'on') return null

  const enable = async () => {
    setBusy(true)
    setError(null)
    try {
      setState(await enablePush())
    } catch (e) {
      setError((e as Error).message)
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="card enable">
      {state === 'off' ? (
        <>
          <p>Get an alert on this device when a new notice arrives.</p>
          <button onClick={enable} disabled={busy}>{busy ? 'Enabling…' : 'Enable notifications'}</button>
        </>
      ) : (
        <p className="muted small">{HINT[state]}</p>
      )}
      {error && <p className="error small">{error}</p>}
    </div>
  )
}
