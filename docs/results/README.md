# Recorded results

## Local: keyword retrieval (real)

`local-keyword-retrieval-run.json` is a complete run of the 91-question set in **keyword** mode, retrieval only,
recorded against the full corpus (233 pages, 3,159 passages) on a local Postgres 16. Keyword search is Postgres
full-text search, so no model is involved and these numbers are real:

| Metric (79 answerable questions) | Value | 95% bootstrap interval |
|---|---|---|
| Hit@1 | 57.0% | 46.8–67.1% |
| Recall@5 | 84.8% | 77.2–92.4% |
| Recall@10 | 89.9% | 83.5–96.2% |
| MRR@10 | 0.688 | 0.604–0.771 |

## Vector, hybrid and re-rank

These need real embeddings and a real chat model, so they are measured on the deployed service (which holds the
API key) and read from its public endpoints: `/api/v1/eval/report` (Markdown) and `/api/v1/eval/summary` (JSON).
Runs made against `scripts/mock-openai` are labelled "mock" everywhere and are tests of the software only.
