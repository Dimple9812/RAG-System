import { useCallback, useEffect, useState, type FormEvent } from 'react'
import { ACCEPT, api, ApiError, isMockRun, MODES, usd, type Collection, type DocumentRow, type EvalRun, type Mode, type UploadResult } from '../api'

/** The token stays in this page's memory only; it is never stored in the browser. */
export default function AdminPage() {
  const [token, setToken] = useState('')
  const [msg, setMsg] = useState<{ ok: boolean; text: string } | null>(null)
  const [collections, setCollections] = useState<Collection[]>([])
  const [selected, setSelected] = useState<string>('')

  const loadCollections = useCallback(() => api.collections().then((cs) => {
    setCollections(cs)
    setSelected((s) => (cs.some((c) => c.id === s) ? s : cs.find((c) => !c.builtin)?.id ?? cs[0]?.id ?? ''))
  }).catch(() => {}), [])
  useEffect(() => { loadCollections() }, [loadCollections])

  async function act(f: () => Promise<string>) {
    setMsg(null)
    try {
      setMsg({ ok: true, text: await f() })
    } catch (e) {
      setMsg({ ok: false, text: e instanceof ApiError ? e.message : 'Request failed' })
    }
  }

  const current = collections.find((c) => c.id === selected)

  return (
    <div className="max-w-3xl">
      <h1 className="mb-2 font-serif text-3xl">Admin</h1>
      <p className="mb-6 text-sm text-ink-2">Changes here spend model budget and need the server's admin token. Anyone can ask questions about the collections you build.</p>

      <label className="mb-6 block">
        <span className="mb-1 block text-sm font-semibold">Admin token</span>
        <input type="password" value={token} onChange={(e) => setToken(e.target.value)} autoComplete="off"
          className="w-full rounded-md border border-rule bg-sheet px-3 py-2" />
      </label>

      {msg && <p role="status" className={`mb-6 rounded-md border-l-4 bg-sheet px-4 py-2 text-sm ${msg.ok ? 'border-kube' : 'border-alert text-alert'}`}>{msg.text}</p>}

      <NewCollection token={token} onCreated={(c) => { loadCollections().then(() => setSelected(c.id)); setMsg({ ok: true, text: `Created “${c.name}”. Now add documents to it.` }) }} onError={(t) => setMsg({ ok: false, text: t })} />

      <section className="mb-8 rounded-lg border border-rule bg-sheet p-5">
        <div className="mb-4 flex flex-wrap items-end gap-3">
          <label className="text-sm">
            <span className="mb-1 block font-semibold">Collection</span>
            <select value={selected} onChange={(e) => setSelected(e.target.value)} className="rounded-md border border-rule bg-sheet px-2 py-1.5">
              {collections.map((c) => <option key={c.id} value={c.id}>{c.name} ({c.documents})</option>)}
            </select>
          </label>
          {current && !current.builtin && (
            <button type="button" disabled={!token}
              onClick={() => window.confirm(`Delete “${current.name}” and all ${current.documents} of its documents? This can't be undone.`)
                && act(async () => { await api.deleteCollection(token, current.id); await loadCollections(); return `Deleted “${current.name}”.` })}
              className="ml-auto rounded-md border border-alert/50 px-3 py-1.5 text-sm text-alert disabled:opacity-40">Delete collection</button>
          )}
        </div>
        {current && <Documents key={current.id} collection={current} token={token} onChange={loadCollections} report={setMsg} />}
      </section>

      <section className="mb-8 rounded-lg border border-rule bg-sheet p-5">
        <h2 className="mb-1 font-semibold">Re-index the Kubernetes sample</h2>
        <p className="mb-3 text-sm text-ink-2">Incremental: only changed pages are re-embedded.</p>
        <button type="button" disabled={!token} onClick={() => act(async () => { await api.ingest(token); return 'Indexing started.' })}
          className="rounded-md bg-ink px-4 py-2 text-sm font-semibold text-white disabled:opacity-40">Re-index now</button>
      </section>

      <EvalSection token={token} act={act} />
    </div>
  )
}

function NewCollection({ token, onCreated, onError }: { token: string; onCreated: (c: Collection) => void; onError: (t: string) => void }) {
  const [name, setName] = useState('')
  const [description, setDescription] = useState('')
  async function submit(e: FormEvent) {
    e.preventDefault()
    try {
      const c = await api.createCollection(token, name, description)
      setName('')
      setDescription('')
      onCreated(c)
    } catch (err) {
      onError(err instanceof ApiError ? err.message : 'Could not create the collection')
    }
  }
  return (
    <form onSubmit={submit} className="mb-8 rounded-lg border border-rule bg-sheet p-5">
      <h2 className="mb-3 font-semibold">New collection</h2>
      <div className="grid gap-3 sm:grid-cols-[1fr_2fr_auto] sm:items-end">
        <label className="text-sm">Name
          <input value={name} onChange={(e) => setName(e.target.value)} maxLength={80} required placeholder="Company handbook"
            className="mt-1 block w-full rounded-md border border-rule px-2 py-1.5" />
        </label>
        <label className="text-sm">What's in it (shown to visitors)
          <input value={description} onChange={(e) => setDescription(e.target.value)} maxLength={300} placeholder="HR policies and benefits, 2026"
            className="mt-1 block w-full rounded-md border border-rule px-2 py-1.5" />
        </label>
        <button type="submit" disabled={!token || !name.trim()} className="rounded-md bg-ink px-4 py-2 text-sm font-semibold text-white disabled:opacity-40">Create</button>
      </div>
    </form>
  )
}

function Documents({ collection, token, onChange, report }: {
  collection: Collection
  token: string
  onChange: () => void
  report: (m: { ok: boolean; text: string } | null) => void
}) {
  const [docs, setDocs] = useState<DocumentRow[] | null>(null)
  const [files, setFiles] = useState<File[]>([])
  const [busy, setBusy] = useState(false)
  const [results, setResults] = useState<UploadResult[] | null>(null)
  const [pickerKey, setPickerKey] = useState(0)
  const load = useCallback(() => api.collection(collection.id).then((r) => setDocs(r.documents)).catch(() => setDocs([])), [collection.id])
  useEffect(() => { load() }, [load])

  async function upload() {
    setBusy(true)
    setResults(null)
    report(null)
    try {
      const r = await api.upload(token, files, collection.id)
      setResults(r.files)
      setFiles([])
      setPickerKey((k) => k + 1)
      load()
      onChange()
    } catch (e) {
      report({ ok: false, text: e instanceof ApiError ? e.message : 'Upload failed' })
    } finally {
      setBusy(false)
    }
  }

  async function remove(d: DocumentRow) {
    if (!window.confirm(`Remove “${d.title}” from this collection?`)) return
    try {
      await api.deleteDocument(token, d.id)
      load()
      onChange()
    } catch (e) {
      report({ ok: false, text: e instanceof ApiError ? e.message : 'Delete failed' })
    }
  }

  return (
    <div>
      {!collection.builtin && (
        <div className="mb-5 rounded-md border border-dashed border-rule p-4">
          <p className="mb-2 text-sm">Add documents: PDF, Word (.docx), HTML, Markdown, text, CSV or TSV, up to 15 MB each, 20 per upload.
            Tables are kept row by row with their column names. Uploading a file with the same name replaces it.</p>
          <input key={pickerKey} type="file" multiple accept={ACCEPT} aria-label="Choose files to add" onChange={(e) => setFiles(Array.from(e.target.files ?? []))} className="text-sm" />
          <button type="button" disabled={!token || files.length === 0 || busy} onClick={upload}
            className="ml-3 rounded-md bg-ink px-4 py-2 text-sm font-semibold text-white disabled:opacity-40">
            {busy ? 'Indexing…' : `Upload ${files.length || ''}`}
          </button>
          {results && (
            <ul className="mt-3 space-y-1 text-sm" aria-live="polite">
              {results.map((r) => (
                <li key={r.file} className={r.status === 'failed' ? 'text-alert' : ''}>
                  <span className="font-semibold">{r.file}</span>: {r.status === 'failed' ? r.error
                    : `${r.status}, ${r.chunksEmbedded ?? 0} passages embedded (${usd(Number(r.costUsd ?? 0))})`}
                </li>
              ))}
            </ul>
          )}
        </div>
      )}
      {docs == null ? <p className="text-sm text-ink-2">Loading…</p> : docs.length === 0 ? (
        <p className="text-sm text-ink-2">No documents yet.</p>
      ) : (
        <table className="w-full text-sm">
          <caption className="mb-2 text-left text-ink-2">{docs.length} documents · {collection.chunks.toLocaleString()} passages</caption>
          <thead><tr className="border-b border-rule text-left"><th className="py-1.5">Document</th><th>Type</th><th>Passages</th><th><span className="sr-only">Actions</span></th></tr></thead>
          <tbody>
            {docs.slice(0, collection.builtin ? 15 : docs.length).map((d) => (
              <tr key={d.id} className="border-b border-rule/60">
                <td className="py-1.5 pr-2">{d.title}</td>
                <td className="text-ink-2">{d.fileType ? `.${d.fileType}` : ''}</td>
                <td className="tabular-nums">{d.chunkCount}</td>
                <td className="text-right">
                  {!d.source.startsWith('k8s:') && (
                    <button type="button" disabled={!token} onClick={() => remove(d)} className="text-alert underline disabled:opacity-40">Remove</button>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {collection.builtin && docs && docs.length > 15 && <p className="mt-2 text-xs text-ink-2">Showing 15 of {docs.length}. The bundled pages are managed by re-indexing.</p>}
    </div>
  )
}

function EvalSection({ token, act }: { token: string; act: (f: () => Promise<string>) => void }) {
  const [runs, setRuns] = useState<EvalRun[]>([])
  const [mode, setMode] = useState<Mode>('hybrid')
  const [answers, setAnswers] = useState(true)
  const [judge, setJudge] = useState(false)
  const [maxCost, setMaxCost] = useState('0.50')
  const refresh = useCallback(() => api.runs().then(setRuns).catch(() => {}), [])
  useEffect(() => {
    refresh()
    const t = setInterval(refresh, 5000)
    return () => clearInterval(t)
  }, [refresh])

  function start(e: FormEvent) {
    e.preventDefault()
    act(async () => {
      const r = await api.startEval(token, { mode, answers, judge: answers && judge, maxCostUsd: Number(maxCost) })
      refresh()
      return `Evaluation run ${r.runId} started.`
    })
  }

  return (
    <>
      <form onSubmit={start} className="mb-8 rounded-lg border border-rule bg-sheet p-5">
        <h2 className="mb-1 font-semibold">Run an evaluation</h2>
        <p className="mb-3 text-sm text-ink-2">Uses the labelled Kubernetes question set, so it always runs on the Kubernetes sample.</p>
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
    </>
  )
}
