import type { Status } from '../api'

const STEPS = [
  { title: 'Turn files into text', body: 'PDF, Word, HTML, Markdown, text, CSV and TSV files are converted to Markdown that keeps their structure: Word heading styles and HTML headings become headings, and tables in every format become one line per row with the column names attached ("Plan: Basic; Price: $5"), so a row still makes sense on its own. The Kubernetes sample has its Hugo shortcodes resolved the same way.' },
  { title: 'Split into passages', body: 'Text is split at headings, then into ~350-token passages with a small overlap; code blocks are never cut in half. Every passage remembers its heading path, which is embedded with it.' },
  { title: 'Index two ways', body: 'Each passage belongs to one collection and is stored in Postgres with a pgvector embedding (HNSW index, cosine distance) and a weighted full-text vector (headings count more than body text). Re-indexing is incremental: unchanged pages are skipped by hash, and unchanged passages reuse their embeddings.' },
  { title: 'Retrieve', body: 'Search stays inside the chosen collection. Keyword search ORs the question\'s terms and ranks by cover density; vector search finds nearest neighbours; hybrid merges the two lists by reciprocal rank fusion, which uses ranks only, so the two kinds of score never need a common scale. Re-ranking asks the chat model to reorder the top 20.' },
  { title: 'Answer from passages only', body: 'The top 6 passages are numbered and given to the model with instructions to cite a number after every fact and to reply with a fixed sentence when the passages don\'t answer. Citation numbers are checked against what was actually given; anything else is flagged.' },
  { title: 'Measure', body: 'A labelled question set about the Kubernetes sample is run through each method on the server. Retrieval is scored against hand-picked answering pages, answers against required key facts, and abstention on questions the docs can\'t answer. Intervals come from bootstrapping over questions.' },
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
        <li>Scanned PDFs (pictures of text) have no text to extract and would need OCR first. Images and charts inside documents aren't read.</li>
        <li>The measured numbers are for the Kubernetes sample. Other collections use the same pipeline, but how well it does on your documents depends on them; a few labelled questions of your own are the way to check.</li>
        <li>The Kubernetes sample is a snapshot of the concepts, Pod configuration tasks and basics tutorials of the English docs, not the whole site.</li>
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
