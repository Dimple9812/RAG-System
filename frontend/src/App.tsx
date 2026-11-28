import { useEffect, useState } from 'react'
import { NavLink, Route, Routes } from 'react-router-dom'
import { api, type Status } from './api'
import AskPage from './pages/AskPage'
import EvalPage from './pages/EvalPage'
import AboutPage from './pages/AboutPage'
import AdminPage from './pages/AdminPage'

const links = [
  { to: '/', label: 'Ask' },
  { to: '/evaluation', label: 'Evaluation' },
  { to: '/about', label: 'How it works' },
  { to: '/admin', label: 'Admin' },
]

export default function App() {
  const [status, setStatus] = useState<Status | null>(null)
  useEffect(() => {
    let alive = true
    const load = () => api.status().then((s) => alive && setStatus(s)).catch(() => {})
    load()
    const t = setInterval(load, 15000)
    return () => {
      alive = false
      clearInterval(t)
    }
  }, [])

  return (
    <div className="min-h-screen">
      <a href="#main" className="sr-only focus:not-sr-only focus:absolute focus:left-3 focus:top-3 bg-sheet px-3 py-2">Skip to content</a>
      <header className="border-b border-rule bg-sheet">
        <div className="mx-auto flex max-w-6xl flex-wrap items-center gap-x-8 gap-y-2 px-5 py-3">
          <NavLink to="/" className="flex items-center gap-2 text-ink no-underline">
            <img src="/favicon.svg" alt="" width={26} height={26} />
            <span className="font-semibold tracking-tight">Docs, answered with sources</span>
          </NavLink>
          <nav aria-label="Main" className="flex gap-1">
            {links.map((l) => (
              <NavLink key={l.to} to={l.to} end
                className={({ isActive }) => `rounded px-3 py-1.5 text-sm ${isActive ? 'bg-ink text-white' : 'text-ink-2 hover:bg-paper hover:text-ink'}`}>
                {l.label}
              </NavLink>
            ))}
          </nav>
          <IndexBadge status={status} />
        </div>
      </header>
      <main id="main" className="mx-auto max-w-6xl px-5 pb-20 pt-8">
        <Routes>
          <Route path="/" element={<AskPage status={status} />} />
          <Route path="/evaluation" element={<EvalPage />} />
          <Route path="/about" element={<AboutPage status={status} />} />
          <Route path="/admin" element={<AdminPage />} />
        </Routes>
      </main>
      <footer className="border-t border-rule py-6 text-center text-xs text-ink-2">
        Answers come only from the selected collection. Sample collection: Kubernetes documentation (CC BY 4.0, The Kubernetes Authors). Source on{' '}
        <a className="underline" href="https://github.com/Dimple9812/RAG-System">GitHub</a>.
      </footer>
    </div>
  )
}

function IndexBadge({ status }: { status: Status | null }) {
  if (!status) return <span className="ml-auto text-xs text-ink-2">Connecting…</span>
  return (
    <span className="ml-auto text-xs text-ink-2" aria-live="polite">
      {status.ingesting ? 'Indexing documents…' : `${status.collections.length} ${status.collections.length === 1 ? 'collection' : 'collections'} · ${status.chunks.toLocaleString()} passages indexed`}
    </span>
  )
}
