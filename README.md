# Ask your documents: RAG with cited answers and an evaluation harness

Upload documents (PDF, Word, HTML, Markdown, text, CSV) into a collection, then ask questions about them. Every
answer is written only from that collection's passages, every claim is cited to the passage it came from, and
when the documents don't cover a question the answer says so instead of guessing.

The Kubernetes documentation ships as a built-in sample collection, with a hand-labelled question set and a
harness that measures four retrieval methods against each other.

**Stack:** Java 21 · Spring Boot 3.5 · Spring AI (OpenAI) · Postgres 16 + pgvector · React 19 + Vite + Tailwind.

## What it does

- **Collections.** The admin creates named collections and uploads files into them. Anyone can pick a
  collection and ask; retrieval (keyword and vector) is filtered to that collection only. On pgvector ≥ 0.8
  filtered vector search keeps using the HNSW index through iterative scans; on older versions it falls back to
  an exact scan, so a small collection inside a large table never loses results.
- **Any document, tables included.** PDF (from glyph positions), Word .docx (parsed from its XML, with heading
  styles kept as headings), HTML (page chrome dropped), Markdown, text, CSV/TSV. Every table, in every format,
  becomes one line per row with its column names attached (`Plan: Team; Price per month: $29`), so a row still
  answers a question after chunking. Up to 15 MB per file, 20 files per upload; one bad file doesn't stop the
  rest, and re-uploading a file with the same name replaces it.
- **Built-in sample.** 242 Markdown pages of the Kubernetes docs (concepts, Pod configuration tasks, basics tutorials).
  Hugo shortcodes are resolved (glossary terms become their text, notes keep their content, code-sample
  includes are dropped), and pages are split at headings and then into ~350-token passages with overlap.
  Each passage keeps its heading path (`Pod Lifecycle > Container restarts`), which is embedded with it.
- **Incremental indexing.** A page whose cleaned text hash is unchanged is skipped; a changed page reuses the
  stored embedding of every passage whose text didn't change; pages removed from disk are deleted. Re-indexing
  the unchanged corpus makes zero embedding calls.
- **Four retrieval modes.**
  - `keyword`: Postgres full-text search. Terms are OR-ed and ranked by `ts_rank_cd`; headings are weighted above body text.
  - `vector`: cosine similarity through an HNSW index.
  - `hybrid`: reciprocal rank fusion (k = 60) of both lists.
  - `hybrid_rerank`: hybrid, then the chat model reorders the top 20 (anything it leaves out keeps its fused order).
- **Cited answers.** The top 6 passages are numbered; the model must cite `[n]` after each fact and use a fixed
  abstention sentence otherwise. Citations are validated against what was actually given, and invalid ones are
  returned and flagged in the UI.
- **Guard rails for a public demo.**
  - Per-IP rate limits (Bucket4j).
  - A shared daily model budget, summed from the database, so it survives restarts.
  - A 500-character question limit.
  - Admin endpoints behind a bearer token.
  - Strict security headers (CSP, `X-Frame-Options: DENY`).
  - Client IPs are only ever stored hashed.
- **No hard-coded models or prices.** Model names and per-million-token prices are configuration, and costs
  are computed from the token counts the provider reports.

## Evaluation

`eval/questions.json` has 91 questions written by hand from the corpus text:

- **79 answerable questions.** Each lists the page or pages that answer it, plus the key facts a correct
  answer must contain (for example `52` *and* one of `11 characters | appends 11`).
- **12 unanswerable questions.** These cover kubeadm token TTLs, Velero, Argo CD, and off-topic questions,
  all absent from this corpus.

`scripts/check_questions.py` (run in CI) verifies that every gold page exists and contains every required fact.

A run executes on the server in the background, and stops at a cost cap you must supply. It stores a row per
question, and the metrics are computed from those rows:

| Metric | Meaning |
|---|---|
| Hit@1, Recall@5/10, MRR@10 | Does a passage from an answering page come back, and how high |
| Answer correct | Not an abstention, and every required fact present |
| False abstentions / Abstains when unanswerable | "I don't know" at the wrong and the right times |
| Citation precision | Share of cited passages that come from an answering page |
| Invalid citations | Answers citing a passage number that was never given |
| Faithfulness (LLM-judged) | A stronger model's verdict on claim support; reported as a model opinion |
| Latency p50/p95, cost per question | From recorded timings and token counts |

Every proportion has a 95% percentile-bootstrap interval (2,000 resamples, fixed seed). Mode-vs-mode comparisons
are paired differences over the same questions.

**Recorded so far** (see `docs/results/`): keyword retrieval on the full corpus has Hit@1 **57.0%** (46.8–67.1),
Recall@5 **84.8%** (77.2–92.4), Recall@10 **89.9%** (83.5–96.2) and MRR@10 **0.688**. These are real: keyword search
uses no model. Vector, hybrid and re-rank numbers come from the deployed service at `/api/v1/eval/report`.

Known limits:
- Relevance is judged per page, not per passage.
- "Answer correct" checks for facts, not for extra wrong claims.
- With 79 questions, differences of a few points are usually inside the intervals.

## API

| Endpoint | Auth | Purpose |
|---|---|---|
| `POST /api/v1/ask` `{question, mode, collection}` | public, rate-limited | Answer with citations, passages, per-stage latency, cost |
| `GET /api/v1/collections`, `/collections/{id}` | public | Collections and their documents |
| `POST /api/v1/search` | public | Retrieval only (keyword mode costs nothing) |
| `GET /api/v1/status` | public | Index size, models, today's budget use |
| `GET /api/v1/eval/summary`, `/eval/runs`, `/eval/runs/{id}`, `/eval/compare`, `/eval/report` | public | Results |
| `POST /api/v1/admin/ingest` | admin | Re-index (incremental) |
| `POST /api/v1/admin/collections` `{name, description}`, `DELETE /admin/collections/{id}` | admin | Manage collections |
| `POST /api/v1/admin/documents` (multipart `file`…, `collection`) | admin | Add files (.pdf .docx .html .md .txt .csv .tsv) |
| `DELETE /api/v1/admin/documents/{id}` | admin | Remove a document |
| `POST /api/v1/admin/eval` `{mode, answers, judge, maxCostUsd, limit?}` | admin | Start a run |

Errors are RFC 7807 problem details with a stable `code`; `429` responses carry `Retry-After`.

## Run it locally

With Docker:

```bash
cp .env.example .env      # set OPENAI_API_KEY, prices, and RAG_ADMIN_TOKEN
docker compose up --build # http://localhost:8080; the corpus is indexed on first start
```

Without an API key, use the mock provider. It is deterministic, costs nothing, and its numbers are tests of
the software only:

```bash
python3 scripts/mock-openai/server.py 9998 &
OPENAI_BASE_URL=http://127.0.0.1:9998 OPENAI_API_KEY=mock RAG_CHAT_MODEL=mock-mini \
  RAG_EMBEDDING_MODEL=mock-embed RAG_JUDGE_MODEL=mock-judge ... mvn -f backend spring-boot:run
```

Tests:
- `cd backend && mvn verify`: 36 unit tests, plus 10 integration tests against a real Postgres with pgvector
  (tested on pgvector 0.6 and 0.8).
  Set `DB_HOST`, `DB_NAME`, `DB_USER` and `DB_PASSWORD`.
- `cd frontend && npm test`

## Layout

```
backend/   Spring Boot app: ingest/, retrieval/, answer/, eval/, web/
frontend/  React UI (Ask, Evaluation, How it works, Admin), built into the jar
corpus/    Kubernetes docs snapshot (CC BY 4.0) + attribution
eval/      Labelled question set
scripts/   Question-set checker, mock OpenAI server
```

Scanned PDFs need OCR first; images inside documents aren't read.

The Kubernetes documentation is © The Kubernetes Authors, CC BY 4.0. See `NOTICE` and `corpus/ATTRIBUTION.md`.
