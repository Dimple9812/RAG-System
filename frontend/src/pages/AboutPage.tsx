import type { Status } from '../api'

const STEPS = [
  { title: 'Clean and split the docs', body: 'Each Markdown page of the Kubernetes docs has its Hugo shortcodes resolved (glossary terms become their text, notes keep their content) and is split at headings, then into ~350-token passages with a small overlap. Every passage remembers its heading path, which is also embedded.' },
  { title: 'Index two ways', body: 'Passages are stored in Postgres with a pgvector embedding (HNSW index, cosine distance) and a weighted full-text vector (headings count more than body text). Re-indexing is incremental: unchanged pages are skipped by hash, and unchanged passages reuse their embeddings.' },
  { title: 'Retrieve', body: 'Keyword search ORs the question\'s terms and ranks by cover density; vector search finds nearest neighbours; hybrid merges the two lists by reciprocal rank fusion, which uses ranks only, so the two kinds of score never need a common scale. Re-ranking asks the chat model to reorder the top 20.' },
  { title: 'Answer from passages only', body: 'The top 6 passages are numbered and given to the model with instructions to cite a number after every fact and to reply with a fixed sentence when the passages don\'t answer. Citation numbers are checked against what was actually given; anything else is flagged.' },
  { title: 'Measure', body: 'A labelled question set is run through each method on the server. Retrieval is scored against hand-picked answering pages, answers against required key facts, and abstention on questions the docs can\'t answer. Intervals come from bootstrapping over questions.' },
]

export default function AboutPage({ status }: { status: Status | null }) {
  return (
    <div className="max-w-3xl">
      <h1 className="mb-6 font-serif text-3xl sm:text-4xl">How it works</h1>
      <ol className="space-y-6">
        {STEPS.map((s, i) => (
          <li key={s.title} className="grid grid-cols-[2rem_1fr] gap-3">
            <span className="font-serif text-2xl text-kube" aria-hidden>{i + 1}</span>
            <div>
              <h2 className="font-semibold">{s.title}</h2>
              <p className="mt-1 leading-relaxed text-ink-2">{s.body}</p>
            </div>
          </li>
        ))}
      </ol>

      <h2 className="mb-2 mt-10 text-lg font-semibold">Limits worth knowing</h2>
      <ul className="list-disc space-y-2 pl-5 leading-relaxed text-ink-2">
        <li>The corpus is a snapshot of the concepts, Pod configuration tasks and basics tutorials of the English docs, not the whole site, and not your cluster's version.</li>
        <li>Retrieval relevance is judged per page: a passage counts if it comes from a page that answers the question, even if that passage itself doesn't.</li>
        <li>“Answer correct” checks that key facts appear. It can't catch a correct fact surrounded by a wrong one; that is what the citation and faithfulness numbers are for, and faithfulness is a language model's judgement.</li>
        <li>The question set was written by one person from the docs text. It is small enough that differences of a few points are usually within noise; the intervals say how much.</li>
      </ul>

      {status && (
        <>
          <h2 className="mb-2 mt-10 text-lg font-semibold">This deployment</h2>
          <dl className="grid grid-cols-[auto_1fr] gap-x-6 gap-y-1 text-sm">
            <dt className="text-ink-2">Answer model</dt><dd>{status.models.chat}</dd>
            <dt className="text-ink-2">Embedding model</dt><dd>{status.models.embedding}</dd>
            <dt className="text-ink-2">Judge model (evaluation only)</dt><dd>{status.models.judge}</dd>
            <dt className="text-ink-2">Question limits</dt><dd>{status.limits.asksPerMinute} a minute, {status.limits.asksPerDay} a day per visitor</dd>
            <dt className="text-ink-2">Shared daily budget</dt><dd>${Number(status.spentTodayUsd).toFixed(3)} of ${Number(status.dailyBudgetUsd).toFixed(2)} used today</dd>
          </dl>
        </>
      )}
    </div>
  )
}
