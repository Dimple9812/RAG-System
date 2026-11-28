import { useEffect, useState } from 'react'
import { api, isMockRun, MODES, pct, usd, type EvalResult, type Metric, type Mode, type Summary } from '../api'
import IntervalChart from '../components/IntervalChart'

const CHART_ROWS = [
  { key: 'hit_at_1', label: 'Hit@1' },
  { key: 'recall_at_5', label: 'Recall@5' },
  { key: 'answer_correct', label: 'Answer correct' },
  { key: 'abstain_accuracy', label: 'Abstains when unanswerable' },
  { key: 'citation_precision', label: 'Citation precision' },
]

const TABLE_ROWS: { key: string; label: string; kind: 'pct' | 'num' | 'ms' | 'usd'; help: string }[] = [
  { key: 'hit_at_1', label: 'Hit@1', kind: 'pct', help: 'Top passage comes from a page that answers the question' },
  { key: 'recall_at_5', label: 'Recall@5', kind: 'pct', help: 'An answering page is among the top 5 passages' },
  { key: 'recall_at_10', label: 'Recall@10', kind: 'pct', help: 'An answering page is among the top 10 passages' },
  { key: 'mrr_at_10', label: 'MRR@10', kind: 'num', help: 'Mean of 1 / rank of the first answering passage' },
  { key: 'answer_correct', label: 'Answer correct', kind: 'pct', help: 'Answer contains every required key fact' },
  { key: 'false_abstain_rate', label: 'False abstentions', kind: 'pct', help: "Said \"I don't know\" to an answerable question" },
  { key: 'abstain_accuracy', label: 'Abstains when unanswerable', kind: 'pct', help: 'Said "I don\'t know" when the docs have no answer' },
  { key: 'citation_precision', label: 'Citation precision', kind: 'pct', help: 'Share of cited passages that come from an answering page' },
  { key: 'invalid_citation_rate', label: 'Invalid citations', kind: 'pct', help: 'Answers citing a passage number that was never given' },
  { key: 'faithfulness_llm_judged', label: 'Faithfulness (LLM-judged)', kind: 'pct', help: 'Claims a judge model found supported by the passages; a model opinion, not ground truth' },
  { key: 'latency_p50_ms', label: 'Latency p50', kind: 'ms', help: 'Median time to retrieve and answer' },
  { key: 'latency_p95_ms', label: 'Latency p95', kind: 'ms', help: '95th percentile time' },
  { key: 'cost_usd_per_question', label: 'Cost per question', kind: 'usd', help: 'Model spend per question, from token counts and configured prices' },
]

export default function EvalPage() {
  const [summary, setSummary] = useState<Summary | null>(null)
  const [error, setError] = useState<string | null>(null)
  const [drill, setDrill] = useState<Mode | null>(null)

  useEffect(() => {
    api.summary().then(setSummary).catch((e) => setError(e.message))
  }, [])

  if (error) return <p role="alert" className="text-alert">{error}</p>
  if (!summary) return <p className="text-ink-2">Loading results…</p>

  const latest = summary.latest
  const modes = MODES.filter((m) => latest[m.id])
  const data: Partial<Record<Mode, Record<string, Metric>>> = Object.fromEntries(modes.map((m) => [m.id, latest[m.id]!.metrics]))
  const anyMock = modes.some((m) => isMockRun(latest[m.id]!.config))

  return (
    <div className="max-w-4xl">
      <h1 className="mb-3 font-serif text-3xl sm:text-4xl">Which retrieval method works best?</h1>
      <p className="mb-2 max-w-3xl text-ink-2">
        Measured on the Kubernetes sample collection: the same {summary.questions} hand-labelled questions go through every method. Each answerable question lists the
        documentation pages that answer it and the key facts a correct answer must contain; the rest are deliberately
        unanswerable from these docs. Every number below is computed from stored per-question results.
      </p>
      <p className="mb-6 text-sm">
        <a className="underline" href="/api/v1/eval/report">Markdown report</a> ·{' '}
        <a className="underline" href="/api/v1/eval/questions">Question set (JSON)</a>
      </p>

      {anyMock && (
        <div role="note" className="mb-6 rounded-md border-l-4 border-alert bg-sheet px-4 py-3 text-sm">
          Some runs below used the local mock model (model names start with “mock”). Their answer and vector numbers test the
          software, not a real model, and should not be read as results.
        </div>
      )}

      {modes.length === 0 ? (
        <p className="rounded-md border border-dashed border-rule bg-sheet px-4 py-6 text-ink-2">
          No evaluation has finished yet. An admin can start one from the Admin page.
        </p>
      ) : (
        <>
          <section className="mb-10 rounded-lg border border-rule bg-sheet p-5">
            <IntervalChart rows={CHART_ROWS} data={data} />
            <p className="mt-2 text-xs text-ink-2">Dot = value; line = 95% bootstrap interval over questions. Overlapping lines mean the difference may be noise.</p>
          </section>

          <div className="overflow-x-auto rounded-lg border border-rule bg-sheet">
            <table className="w-full text-sm">
              <caption className="sr-only">All metrics by retrieval method</caption>
              <thead>
                <tr className="border-b border-rule text-left">
                  <th scope="col" className="px-4 py-3">Metric</th>
                  {modes.map((m) => (
                    <th key={m.id} scope="col" className="px-4 py-3 whitespace-nowrap">
                      {m.label}
                      <div className="text-xs font-normal text-ink-2">run {latest[m.id]!.runId}{isMockRun(latest[m.id]!.config) ? ' · mock' : ''}</div>
                    </th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {TABLE_ROWS.filter((r) => modes.some((m) => data[m.id]?.[r.key])).map((r) => (
                  <tr key={r.key} className="border-b border-rule/60 last:border-0">
                    <th scope="row" className="px-4 py-2.5 text-left font-normal">
                      {r.label}
                      <div className="text-xs text-ink-2">{r.help}</div>
                    </th>
                    {modes.map((m) => <td key={m.id} className="px-4 py-2.5 align-top tabular-nums">{fmt(data[m.id]?.[r.key], r.kind)}</td>)}
                  </tr>
                ))}
                <tr>
                  <th scope="row" className="px-4 py-2.5 text-left font-normal">Models</th>
                  {modes.map((m) => {
                    const c = latest[m.id]!.config
                    return <td key={m.id} className="px-4 py-2.5 text-xs text-ink-2">{String(c.chatModel)}<br />{String(c.embeddingModel)}{c.judgeModel ? <><br />judge {String(c.judgeModel)}</> : null}</td>
                  })}
                </tr>
              </tbody>
            </table>
          </div>

          <section className="mt-10">
            <h2 className="mb-3 text-lg font-semibold">Questions that went wrong</h2>
            <div className="mb-4 flex flex-wrap gap-2">
              {modes.map((m) => (
                <button key={m.id} type="button" onClick={() => setDrill(drill === m.id ? null : m.id)}
                  className={`rounded-full border px-3 py-1 text-sm ${drill === m.id ? 'border-ink bg-ink text-white' : 'border-rule bg-sheet'}`}>
                  {m.label}
                </button>
              ))}
            </div>
            {drill && <Failures runId={latest[drill]!.runId} />}
          </section>
        </>
      )}
    </div>
  )
}

function fmt(m: Metric | undefined, kind: string) {
  const v = m?.value
  if (v?.value == null) return '–'
  if (kind === 'usd') return usd(v.value)
  if (kind === 'ms') return `${Math.round(v.value)} ms`
  if (kind === 'num') return <>{v.value.toFixed(3)}{v.low != null && <div className="text-xs text-ink-2">{v.low.toFixed(3)}–{v.high!.toFixed(3)}</div>}</>
  return <>{pct(v.value)}{v.low != null && <div className="text-xs text-ink-2">{pct(v.low)}–{pct(v.high)} · n={v.n}</div>}</>
}

function Failures({ runId }: { runId: number }) {
  const [rows, setRows] = useState<EvalResult[] | null>(null)
  const [qs, setQs] = useState<Record<string, string>>({})
  useEffect(() => {
    setRows(null)
    api.run(runId).then((r) => setRows(r.results))
    api.questions().then((q) => setQs(Object.fromEntries(q.questions.map((x) => [x.id, x.question]))))
  }, [runId])
  if (!rows) return <p className="text-ink-2">Loading…</p>
  const bad = rows.filter((r) => r.answerable
    ? (r.firstGoldRank == null || r.firstGoldRank > 5 || (r.abstained != null && (r.abstained || !r.checkPassed)))
    : r.abstained === false)
  if (bad.length === 0) return <p className="text-ink-2">No failures in this run.</p>
  return (
    <ul className="space-y-2">
      {bad.map((r) => (
        <li key={r.questionId} className="rounded-md border border-rule bg-sheet px-4 py-3 text-sm">
          <div className="font-semibold">{r.questionId}: {qs[r.questionId] ?? ''}</div>
          <div className="text-ink-2">
            {r.answerable ? `first answering passage at rank ${r.firstGoldRank ?? 'none in top 10'}` : 'unanswerable'}
            {r.checkDetail ? ` · ${r.checkDetail}` : ''}
          </div>
          {r.answer && <p className="mt-1 font-serif text-ink-2">{r.answer}</p>}
        </li>
      ))}
    </ul>
  )
}
