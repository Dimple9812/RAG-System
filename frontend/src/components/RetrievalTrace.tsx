import { useState } from 'react'
import type { Chunk, Mode } from '../api'

/**
 * Where each passage given to the model ranked in keyword search, in vector search, and in the final
 * order. Lines connect a passage's positions; cited passages are drawn in ink, the rest in grey.
 * Only modes that ran a retriever show its column.
 */
export default function RetrievalTrace({ chunks, mode, cited, active, onActive }: {
  chunks: Chunk[]
  mode: Mode
  cited: Set<number>
  active: number | null
  onActive: (n: number | null) => void
}) {
  const [hover, setHover] = useState<number | null>(null)
  const cols: { key: 'keywordRank' | 'vectorRank' | 'final'; label: string }[] = []
  if (mode !== 'vector') cols.push({ key: 'keywordRank', label: 'Keyword' })
  if (mode !== 'keyword') cols.push({ key: 'vectorRank', label: 'Vector' })
  cols.push({ key: 'final', label: mode === 'hybrid_rerank' ? 'After re-rank' : 'Given to model' })

  const maxRank = Math.max(10, ...chunks.flatMap((c) => [c.keywordRank ?? 0, c.vectorRank ?? 0]))
  const W = 300, H = 230, top = 28, bottom = 14
  const x = (i: number) => (cols.length === 1 ? W / 2 : 40 + (i * (W - 80)) / (cols.length - 1))
  // log scale: the top ranks, where the decision happens, get the room
  const y = (rank: number) => top + (Math.log(Math.min(rank, maxRank)) / Math.log(maxRank)) * (H - top - bottom)
  const pos = (c: Chunk, i: number, k: typeof cols[number]['key']) => (k === 'final' ? i + 1 : c[k])
  const focus = hover ?? active

  return (
    <figure className="m-0">
      <figcaption className="mb-1 text-sm font-semibold">Retrieval trace</figcaption>
      <p className="mb-2 text-xs text-ink-2">
        Rank of each passage in every list it came from (1 = top). Missing dots: that search didn't return it in its top {maxRank > 30 ? maxRank : 30}.
      </p>
      <svg viewBox={`0 0 ${W} ${H}`} className="w-full" role="img"
        aria-label={`Ranks of ${chunks.length} passages in ${cols.map((c) => c.label).join(', ')}`}>
        {cols.map((c, i) => (
          <g key={c.key}>
            <line x1={x(i)} x2={x(i)} y1={top - 6} y2={H - bottom + 4} stroke="var(--color-rule)" strokeWidth={1} />
            <text x={x(i)} y={12} textAnchor="middle" fontSize={11} fill="var(--color-ink-2)">{c.label}</text>
          </g>
        ))}
        {[1, 2, 5, 10, maxRank].filter((r, i, a) => a.indexOf(r) === i && r <= maxRank).map((r) => (
          <text key={r} x={4} y={y(r) + 3} fontSize={9} fill="var(--color-ink-2)">{r}</text>
        ))}
        {chunks.map((c, idx) => {
          const n = idx + 1
          const isCited = cited.has(n)
          const on = focus === n
          const color = on ? 'var(--color-kube)' : isCited ? 'var(--color-ink)' : '#a3adbd'
          const pts = cols.map((col, i) => ({ i, r: pos(c, idx, col.key) })).filter((p) => p.r != null) as { i: number; r: number }[]
          return (
            <g key={c.chunkId} onMouseEnter={() => setHover(n)} onMouseLeave={() => setHover(null)}
              onClick={() => onActive(active === n ? null : n)} style={{ cursor: 'pointer' }} opacity={focus && !on ? 0.35 : 1}>
              <title>{`[${n}] ${c.title} — ${c.headingPath}`}</title>
              {pts.slice(1).map((p, k) => (
                <line key={k} x1={x(pts[k].i)} y1={y(pts[k].r)} x2={x(p.i)} y2={y(p.r)} stroke={color} strokeWidth={on ? 2.5 : 2} />
              ))}
              {pts.map((p) => (
                <circle key={p.i} cx={x(p.i)} cy={y(p.r)} r={on ? 6 : 4.5} fill={color} stroke="var(--color-sheet)" strokeWidth={2} />
              ))}
              <text x={x(cols.length - 1) + 10} y={y(idx + 1) + 4} fontSize={11} fill={color} fontWeight={isCited ? 700 : 400}>[{n}]</text>
              {/* generous invisible hit target along the line */}
              {pts.length > 1 && (
                <polyline points={pts.map((p) => `${x(p.i)},${y(p.r)}`).join(' ')} fill="none" stroke="transparent" strokeWidth={14} />
              )}
            </g>
          )
        })}
      </svg>
      <div className="mt-1 flex gap-4 text-xs text-ink-2">
        <span><svg width="18" height="8" aria-hidden><line x1="0" y1="4" x2="18" y2="4" stroke="var(--color-ink)" strokeWidth="2" /></svg> cited in the answer</span>
        <span><svg width="18" height="8" aria-hidden><line x1="0" y1="4" x2="18" y2="4" stroke="#a3adbd" strokeWidth="2" /></svg> given but not cited</span>
      </div>
    </figure>
  )
}
