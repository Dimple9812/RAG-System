// Typed client for the Spring Boot API (same origin in production).

export type Mode = 'keyword' | 'vector' | 'hybrid' | 'hybrid_rerank'

export const MODES: { id: Mode; label: string; blurb: string }[] = [
  { id: 'keyword', label: 'Keyword', blurb: 'Postgres full-text search only. No model calls to find passages.' },
  { id: 'vector', label: 'Vector', blurb: 'Embedding similarity through a pgvector HNSW index.' },
  { id: 'hybrid', label: 'Hybrid', blurb: 'Keyword and vector results merged by reciprocal rank fusion.' },
  { id: 'hybrid_rerank', label: 'Hybrid + re-rank', blurb: 'Hybrid, then a language model reorders the top 20.' },
]

export type Chunk = {
  chunkId: number
  source: string
  title: string
  url?: string
  headingPath: string
  content: string
  score: number
  keywordRank?: number
  vectorRank?: number
  rerankRank?: number
}

export type Citation = { n: number; title: string; url?: string; headingPath: string; source: string; snippet: string }

export type Answer = {
  answer: string
  abstained: boolean
  citations: Citation[]
  invalidCitations: number[]
  context: Chunk[]
  costUsd: number
  stageMs: Record<string, number>
  inputTokens: number
  outputTokens: number
}

export type Collection = {
  id: string
  name: string
  description?: string
  builtin: boolean
  createdAt: string
  documents: number
  chunks: number
}

export type DocumentRow = {
  id: number
  source: string
  title: string
  url?: string
  fileType?: string
  sizeBytes?: number
  chunkCount: number
  ingestedAt: string
}

export type UploadResult = { file: string; status: 'added' | 'updated' | 'unchanged' | 'failed'; chunksEmbedded?: number; costUsd?: number; error?: string }

export type Status = {
  collections: Collection[]
  documents: number
  chunks: number
  ingesting: boolean
  models: { chat: string; embedding: string; judge: string }
  dailyBudgetUsd: number
  spentTodayUsd: number
  limits: { asksPerMinute: number; asksPerDay: number }
}

export type Interval = { value: number | null; low?: number | null; high?: number | null; n: number }
export type Metric = { name: string; over: string; value: Interval }

export type EvalRun = {
  id: number
  createdAt: string
  finishedAt?: string
  status: string
  mode: string
  answers: boolean
  judge: boolean
  questionSet: string
  config: Record<string, unknown>
  metrics?: Record<string, Metric>
  costUsd: number
  error?: string
}

export type EvalResult = {
  questionId: string
  answerable: boolean
  firstGoldRank?: number
  answer?: string
  abstained?: boolean
  checkPassed?: boolean
  checkDetail?: string
  citationPrecision?: number
  faithfulness?: number
  latencyMs: number
}

export type Summary = {
  running: boolean
  questions: number
  latest: Partial<Record<Mode, { runId: number; status: string; answers: boolean; judge: boolean; metrics: Record<string, Metric>; config: Record<string, unknown> }>>
}

export type Question = { id: string; question: string; gold: string[] }

export class ApiError extends Error {
  status: number
  code?: string
  retryAfter?: number
  constructor(status: number, message: string, code?: string, retryAfter?: number) {
    super(message)
    this.status = status
    this.code = code
    this.retryAfter = retryAfter
  }
}

async function call<T>(path: string, init?: RequestInit, token?: string): Promise<T> {
  const headers = new Headers(init?.headers)
  if (init?.body && !(init.body instanceof FormData)) headers.set('Content-Type', 'application/json')
  if (token) headers.set('Authorization', `Bearer ${token}`)
  let res: Response
  try {
    res = await fetch(path, { ...init, headers })
  } catch {
    throw new ApiError(0, 'Could not reach the server. It may be waking up; try again in a minute.')
  }
  const text = await res.text()
  const body = text ? safeJson(text) : null
  if (!res.ok) {
    const retry = res.headers.get('Retry-After')
    throw new ApiError(res.status, body?.detail ?? `Request failed (${res.status})`, body?.code, retry ? Number(retry) : undefined)
  }
  return (body ?? text) as T
}

function safeJson(t: string) {
  try {
    return JSON.parse(t)
  } catch {
    return null
  }
}

export const api = {
  status: () => call<Status>('/api/v1/status'),
  ask: (question: string, mode: Mode, collection: string) =>
    call<Answer>('/api/v1/ask', { method: 'POST', body: JSON.stringify({ question, mode, collection }) }),
  collections: () => call<Collection[]>('/api/v1/collections'),
  collection: (id: string) => call<{ collection: Collection; documents: DocumentRow[] }>(`/api/v1/collections/${encodeURIComponent(id)}`),
  createCollection: (token: string, name: string, description: string) =>
    call<Collection>('/api/v1/admin/collections', { method: 'POST', body: JSON.stringify({ name, description }) }, token),
  deleteCollection: (token: string, id: string) =>
    call<void>(`/api/v1/admin/collections/${encodeURIComponent(id)}`, { method: 'DELETE' }, token),
  deleteDocument: (token: string, id: number) => call<void>(`/api/v1/admin/documents/${id}`, { method: 'DELETE' }, token),
  summary: () => call<Summary>('/api/v1/eval/summary'),
  runs: () => call<EvalRun[]>('/api/v1/eval/runs'),
  run: (id: number) => call<{ run: EvalRun; metrics?: Record<string, Metric>; completed: number; results: EvalResult[] }>(`/api/v1/eval/runs/${id}`),
  questions: () => call<{ version: string; questions: Question[] }>('/api/v1/eval/questions'),
  ingest: (token: string) => call<{ status: string }>('/api/v1/admin/ingest', { method: 'POST' }, token),
  startEval: (token: string, body: { mode: Mode; answers: boolean; judge: boolean; maxCostUsd: number; limit?: number }) =>
    call<{ runId: number }>('/api/v1/admin/eval', { method: 'POST', body: JSON.stringify(body) }, token),
  upload: (token: string, files: File[], collection: string) => {
    const fd = new FormData()
    files.forEach((f) => fd.append('file', f))
    fd.append('collection', collection)
    return call<{ collection: string; files: UploadResult[] }>('/api/v1/admin/documents', { method: 'POST', body: fd }, token)
  },
}

/** Mock runs (local development) must never be mistaken for real model results. */
export function isMockRun(config: Record<string, unknown>): boolean {
  return [config.chatModel, config.embeddingModel].some((m) => typeof m === 'string' && m.startsWith('mock'))
}

export const ACCEPT = '.pdf,.docx,.html,.htm,.md,.markdown,.txt,.csv,.tsv'

export const usd = (x: number) => (x < 0.01 ? `$${x.toFixed(5)}` : `$${x.toFixed(3)}`)
export const pct = (x: number | null | undefined) => (x == null ? '–' : `${(100 * x).toFixed(1)}%`)
