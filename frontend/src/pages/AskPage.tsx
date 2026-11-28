import { useEffect, useMemo, useRef, useState, type FormEvent } from 'react'
import { api, ApiError, MODES, usd, type Answer, type Mode, type Status } from '../api'
import AnswerText from '../components/AnswerText'
import RetrievalTrace from '../components/RetrievalTrace'

const STARTERS = [
  'What is the maximum length of a CronJob name?',
  'How long does a Pod get to shut down before it is killed?',
  'What port range do NodePort Services use?',
  'How do I run a container as a sidecar?',
  'What happens when a readiness probe fails?',
]

export default function AskPage({ status }: { status: Status | null }) {
  const [question, setQuestion] = useState('')
  const [mode, setMode] = useState<Mode>('hybrid')
  const [asked, setAsked] = useState<{ q: string; mode: Mode } | null>(null)
  const [answer, setAnswer] = useState<Answer | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [busy, setBusy] = useState(false)
  const [active, setActive] = useState<number | null>(null)
  const sourcesRef = useRef<HTMLOListElement>(null)

  const cited = useMemo(() => new Set(answer?.citations.map((c) => c.n) ?? []), [answer])

  async function ask(q: string, m: Mode) {
    if (!q.trim() || busy) return
    setBusy(true)
    setError(null)
    setActive(null)
    try {
      const a = await api.ask(q.trim(), m)
      setAnswer(a)
      setAsked({ q: q.trim(), mode: m })
    } catch (e) {
      setAnswer(null)
      setError(e instanceof ApiError ? e.message : 'Something went wrong.')
    } finally {
      setBusy(false)
    }
  }

  function submit(e: FormEvent) {
    e.preventDefault()
    ask(question, mode)
  }

  useEffect(() => {
    if (active != null) document.getElementById(`source-${active}`)?.scrollIntoView({ block: 'nearest', behavior: 'smooth' })
  }, [active])

  const empty = status != null && status.chunks === 0

  return (
    <div>
      <form onSubmit={submit} className="mb-8" aria-label="Ask a question">
        <label htmlFor="q" className="mb-3 block font-serif text-3xl leading-tight sm:text-4xl">
          Ask the Kubernetes documentation.
        </label>
        <p className="mb-5 max-w-2xl text-ink-2">
          Every answer is written only from passages of the official docs, and every claim points to the passage it came from.
          When the docs don't cover it, it says so.
        </p>
        <div className="flex flex-col gap-3 sm:flex-row">
          <input id="q" value={question} onChange={(e) => setQuestion(e.target.value)} maxLength={500} autoComplete="off"
            placeholder="e.g. How do I keep a Pod off a node with a taint?"
            className="min-w-0 flex-1 rounded-md border border-rule bg-sheet px-4 py-3 font-serif text-lg shadow-[inset_0_1px_2px_rgba(20,33,61,0.06)] placeholder:text-ink-2/60" />
          <button type="submit" disabled={busy || !question.trim() || empty}
            className="rounded-md bg-ink px-6 py-3 font-semibold text-white hover:bg-kube-deep disabled:opacity-40">
            {busy ? 'Searching…' : 'Ask'}
          </button>
        </div>
        <fieldset className="mt-4">
          <legend className="mb-2 text-sm text-ink-2">How to find passages</legend>
          <div className="flex flex-wrap gap-2" role="radiogroup">
            {MODES.map((m) => (
              <label key={m.id} title={m.blurb}
                className={`cursor-pointer rounded-full border px-3 py-1 text-sm has-[:focus-visible]:outline has-[:focus-visible]:outline-3 has-[:focus-visible]:outline-kube ${mode === m.id ? 'border-ink bg-ink text-white' : 'border-rule bg-sheet text-ink-2 hover:border-ink-2'}`}>
                <input type="radio" name="mode" value={m.id} checked={mode === m.id} onChange={() => setMode(m.id)} className="sr-only" />
                {m.label}
              </label>
            ))}
          </div>
          <p className="mt-2 text-xs text-ink-2">{MODES.find((m) => m.id === mode)?.blurb}</p>
        </fieldset>
        {!answer && !busy && (
          <div className="mt-6">
            <p className="mb-2 text-sm text-ink-2">Try one:</p>
            <ul className="flex flex-wrap gap-2">
              {STARTERS.map((s) => (
                <li key={s}>
                  <button type="button" onClick={() => { setQuestion(s); ask(s, mode) }} disabled={empty}
                    className="rounded border border-dashed border-rule px-3 py-1.5 text-left text-sm text-ink hover:border-kube hover:text-kube disabled:opacity-40">
                    {s}
                  </button>
                </li>
              ))}
            </ul>
          </div>
        )}
        {empty && <p className="mt-4 text-sm text-alert">The index is empty. An admin needs to run indexing first.</p>}
      </form>

      {error && <div role="alert" className="mb-6 rounded-md border border-alert/40 bg-sheet px-4 py-3 text-alert">{error}</div>}

      {answer && asked && (
        <section aria-live="polite" className="grid gap-8 lg:grid-cols-[minmax(0,1fr)_320px]">
          <article className="rounded-lg border border-rule bg-sheet p-6 sm:p-8">
            <h2 className="mb-4 text-sm text-ink-2">
              {asked.q} <span className="whitespace-nowrap">· {MODES.find((m) => m.id === asked.mode)?.label}</span>
            </h2>
            {answer.abstained ? (
              <p className="font-serif text-[1.13rem] italic leading-[1.7] text-ink-2">
                The documentation passages found don't answer this, so no answer was made up.
                Try rephrasing, or pick another search method.
              </p>
            ) : (
              <AnswerText text={answer.answer} valid={cited} onCite={setActive} />
            )}
            {answer.invalidCitations.length > 0 && (
              <p className="mt-3 text-sm text-alert">The model cited passage {answer.invalidCitations.join(', ')}, which it was not given; those markers are flagged.</p>
            )}

            {answer.citations.length > 0 && (
              <>
                <h3 className="mb-3 mt-8 border-t border-rule pt-5 text-sm font-semibold">Sources</h3>
                <ol ref={sourcesRef} className="space-y-3">
                  {answer.citations.map((c) => (
                    <li key={c.n} id={`source-${c.n}`}
                      className={`rounded-md border-l-4 px-4 py-2 transition-colors ${active === c.n ? 'border-kube bg-mark/50' : 'border-rule'}`}>
                      <div className="text-sm">
                        <span className="mr-2 font-semibold text-kube">[{c.n}]</span>
                        {c.url ? <a href={c.url} className="font-semibold underline decoration-rule underline-offset-2 hover:decoration-kube" target="_blank" rel="noreferrer">{c.title}</a>
                          : <span className="font-semibold">{c.title}</span>}
                        <span className="text-ink-2"> — {c.headingPath.split(' > ').slice(1).join(' › ') || 'Introduction'}</span>
                      </div>
                      <p className="mt-1 font-serif text-[0.95rem] leading-snug text-ink-2">{c.snippet}</p>
                    </li>
                  ))}
                </ol>
              </>
            )}
            <Meta answer={answer} />
          </article>

          <aside className="space-y-6">
            <div className="rounded-lg border border-rule bg-sheet p-4">
              <RetrievalTrace chunks={answer.context} mode={asked.mode} cited={cited} active={active} onActive={setActive} />
            </div>
            <details className="rounded-lg border border-rule bg-sheet p-4">
              <summary className="cursor-pointer text-sm font-semibold">All {answer.context.length} passages given to the model</summary>
              <ol className="mt-3 space-y-3">
                {answer.context.map((c, i) => (
                  <li key={c.chunkId} className="text-xs">
                    <div className={`font-semibold ${cited.has(i + 1) ? 'text-ink' : 'text-ink-2'}`}>[{i + 1}] {c.title}</div>
                    <div className="text-ink-2">{c.headingPath}</div>
                    <p className="mt-1 line-clamp-4 font-serif text-[0.8rem] text-ink-2">{c.content}</p>
                  </li>
                ))}
              </ol>
            </details>
          </aside>
        </section>
      )}
    </div>
  )
}

function Meta({ answer }: { answer: Answer }) {
  const stages = Object.entries(answer.stageMs).filter(([k]) => k !== 'total')
  return (
    <p className="mt-8 border-t border-rule pt-4 text-xs text-ink-2">
      {answer.stageMs.total} ms total ({stages.map(([k, v]) => `${k} ${v} ms`).join(', ')}) · model cost {usd(answer.costUsd)} ·{' '}
      {answer.inputTokens.toLocaleString()} input / {answer.outputTokens.toLocaleString()} output tokens
    </p>
  )
}
