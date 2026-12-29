import { useEffect } from 'react'
import { useQuery, useQueryClient } from '@tanstack/react-query'
import { Link, Navigate, Route, Routes, useNavigate } from 'react-router'
import { api, ApiError } from './api'
import { detachPush } from './push'
import { routerPath } from './base'
import { LoginPage } from './pages/LoginPage'
import { InboxPage } from './pages/InboxPage'
import { NoticePage } from './pages/NoticePage'
import { ChooseProfilePage } from './pages/ChooseProfilePage'
import { PatientSwitcher } from './components/PatientSwitcher'

export function App() {
  const me = useQuery({ queryKey: ['me'], queryFn: api.me })
  const qc = useQueryClient()
  const navigate = useNavigate()

  // Messages from the service worker: a push arrived (refresh now), or a notification was clicked (open it).
  useEffect(() => {
    if (!('serviceWorker' in navigator)) return
    const onMessage = (e: MessageEvent) => {
      const msg = e.data as { type?: string; url?: string } | null
      if (msg?.type === 'sehati-notice') {
        void qc.invalidateQueries({ queryKey: ['notifications'] })
        void qc.invalidateQueries({ queryKey: ['me'] })
      } else if (msg?.type === 'sehati-open' && msg.url) {
        navigate(routerPath(msg.url))   // the push link carries the base path
      }
    }
    navigator.serviceWorker.addEventListener('message', onMessage)
    return () => navigator.serviceWorker.removeEventListener('message', onMessage)
  }, [qc, navigate])

  if (me.isPending) return <div className="center muted">Loading…</div>

  const signedOut = me.error instanceof ApiError && me.error.status === 401
  if (me.isError && !signedOut) {
    return <div className="center error pad">Sehati is not reachable: {me.error.message}</div>
  }

  if (signedOut) {
    return (
      <Routes>
        <Route path="/login" element={<LoginPage />} />
        <Route path="*" element={<Navigate to="/login" replace state={{ from: routerPath(location.pathname) }} />} />
      </Routes>
    )
  }

  const logout = async () => {
    await detachPush()
    await api.logout()
    qc.clear()
    navigate('/login')
  }

  const current = me.data!
  return (
    <div className="app">
      <header className="topbar">
        <Link to="/" className="brand">Sehati</Link>
        <div className="user">
          {current.chosen && <PatientSwitcher me={current} />}
          <button className="link" onClick={logout}>Sign out</button>
        </div>
      </header>
      <main>
        {/* Signed in with a mobile number several patients share: pick whom to view first */}
        {!current.chosen ? <ChooseProfilePage me={current} /> : <Routes>
          <Route path="/" element={<InboxPage />} />
          <Route path="/notices" element={<Navigate to="/" replace />} />
          <Route path="/notices/:id" element={<NoticePage />} />
          <Route path="*" element={<Navigate to="/" replace />} />
        </Routes>}
      </main>
    </div>
  )
}
