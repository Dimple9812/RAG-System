import { useEffect, useState, type FormEvent } from 'react'
import { api, ApiError, isMockRun, MODES, usd, type EvalRun, type Mode } from '../api'

/** The token stays in this page's memory only; it is never stored in the browser. */
export default function AdminPage() {
  const [token, setToken] = useState('')
  const [msg, setMsg] = useState<{ ok: boolean; text: string } | null>(null)
  const [runs, setRuns] = useState<EvalRun[]>([])
  const [mode, setMode] = useState<Mode>('hybrid')
  const [answers, setAnswers] = useState(true)
  const [judge, setJudge] = useState(false)
  const [maxCost, setMaxCost] = useState('0.50')
  const [file, setFile] = useState<File | null>(null)

  const refresh = () => api.runs().then(setRuns).catch(() => {})
  useEffect(() => {
    refresh()
    const t = setInterval(refresh, 5000)
    return () => clearInterval(t)
  }, [])

  async function act(f: () => Promise<string>) {
    setMsg(null)
    try {
      setMsg({ ok: true, text: await f() })
      refresh()
    } catch (e) {
      setMsg({ ok: false, text: e instanceof ApiError ? e.message : 'Request failed' })
    }
  }

  function startEval(e: FormEvent) {
    e.preventDefault()
    act(async () => {
      const r = await api.startEval(token, { mode, answers, judge: answers && judge, maxCostUsd: Number(maxCost) })
      return `Evaluation run ${r.runId} started.`
    })
  }

  return (
    <div className="max-w-3xl">
      <h1 className="mb-2 font-serif text-3xl">Admin</h1>
      <p className="mb-6 text-sm text-ink-2">Actions here spend model budget and need the server's admin token.</p>

      <label className="mb-6 block">
        <span className="mb-1 block text-sm font-semibold">Admin token</span>
        <input type="password" value={token} onChange={(e) => setToken(e.target.value)} autoComplete="off"
          className="w-full rounded-md border border-rule bg-sheet px-3 py-2" />
      </label>

      {msg && <p role="status" className={`mb-6 rounded-md px-4 py-2 text-sm ${msg.ok ? 'bg-sheet text-ink' : 'bg-sheet text-alert'}`}>{msg.text}</p>}

      <section className="mb-8 rounded-lg border border-rule bg-sheet p-5">
        <h2 className="mb-1 font-semibold">Re-index the documentation</h2>
        <p className="mb-3 text-sm text-ink-2">Incremental: only changed pages are re-embedded.</p>
        <button type="button" disabled={!token} onClick={() => act(async () => { await api.ingest(token); return 'Indexing started.' })}
          className="rounded-md bg-ink px-4 py-2 text-sm font-semibold text-white disabled:opacity-40">Re-index now</button>
      </section>

      <form onSubmit={startEval} className="mb-8 rounded-lg border border-rule bg-sheet p-5">
        <h2 className="mb-3 font-semibold">Run an evaluation</h2>
        <div className="grid gap-4 sm:grid-cols-2">
          <label className="text-sm">Retrieval method
            <select value={mode} onChange={(e) => setMode(e.target.value as Mode)} className="mt-1 block w-full rounded-md border border-rule bg-sheet px-2 py-1.5">
              {MODES.map((m) => <option key={m.id} value={m.id}>{m.label}</option>)}
            </select>
          </label>
          <label className="text-sm">Stop after spending (USD)
            <input type="number" min="0.01" step="0.01" value={maxCost} onChange={(e) => setMaxCost(e.target.value)}
              className="mt-1 block w-full rounded-md border border-rule bg-sheet px-2 py-1.5" />
          </label>
          <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={answers} onChange={(e) => setAnswers(e.target.checked)} /> Generate answers (not only retrieval)</label>
          <label className="flex items-center gap-2 text-sm"><input type="checkbox" checked={judge && answers} disabled={!answers} onChange={(e) => setJudge(e.target.checked)} /> Judge faithfulness with the judge model</label>
        </div>
        <button type="submit" disabled={!token} className="mt-4 rounded-md bg-ink px-4 py-2 text-sm font-semibold text-white disabled:opacity-40">Start run</button>
      </form>

      <section className="mb-8 rounded-lg border border-rule bg-sheet p-5">
        <h2 className="mb-1 font-semibold">Add a document</h2>
        <p className="mb-3 text-sm text-ink-2">Markdown, text or PDF. PDF tables are kept row by row with their column names.</p>
        <input type="file" accept=".md,.markdown,.txt,.pdf" onChange={(e) => setFile(e.target.files?.[0] ?? null)} className="text-sm" />
        <button type="button" disabled={!token || !file}
          onClick={() => file && act(async () => { const r = await api.upload(token, file); return `${r.source}: ${r.added ? 'added' : r.updated ? 'updated' : 'unchanged'}, ${r.chunksEmbedded} passages embedded (${usd(r.costUsd)}).` })}
          className="ml-3 rounded-md bg-ink px-4 py-2 text-sm font-semibold text-white disabled:opacity-40">Upload</button>
      </section>

      <h2 className="mb-2 font-semibold">Recent evaluation runs</h2>
      <table className="w-full text-sm">
        <thead><tr className="border-b border-rule text-left"><th className="py-2">Run</th><th>Method</th><th>Status</th><th>Answers</th><th>Cost</th></tr></thead>
        <tbody>
          {runs.map((r) => (
            <tr key={r.id} className="border-b border-rule/60">
              <td className="py-1.5">{r.id}{isMockRun(r.config) ? <span className="ml-1 text-xs text-alert">mock</span> : null}</td>
              <td>{r.mode.toLowerCase()}</td>
              <td>{r.status.toLowerCase().replace('_', ' ')}</td>
              <td>{r.answers ? (r.judge ? 'yes + judge' : 'yes') : 'retrieval only'}</td>
              <td className="tabular-nums">{usd(Number(r.costUsd))}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  )
}
