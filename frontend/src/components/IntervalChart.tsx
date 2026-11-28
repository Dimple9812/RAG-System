import { useState } from 'react'
import { MODES, pct, type Metric, type Mode } from '../api'

export const MODE_COLOR: Record<Mode, string> = {
  keyword: 'var(--color-m-keyword)',
  vector: 'var(--color-m-vector)',
  hybrid: 'var(--color-m-hybrid)',
  hybrid_rerank: 'var(--color-m-rerank)',
}
// a second, non-colour cue per mode
const SHAPE: Record<Mode, 'circle' | 'square' | 'diamond' | 'triangle'> = {
  keyword: 'square', vector: 'triangle', hybrid: 'circle', hybrid_rerank: 'diamond',
}

/** Dot = mean, whisker = 95% bootstrap interval. All metrics share one 0–100% axis. */
export default function IntervalChart({ rows, data }: {
  rows: { key: string; label: string }[]
  data: Partial<Record<Mode, Record<string, Metric>>>
}) {
  const [tip, setTip] = useState<{ x: number; y: number; text: string } | null>(null)
  const modes = MODES.filter((m) => data[m.id])
  const W = 720, labelW = 190, right = 24, rowH = 22 + modes.length * 16, top = 30
  const H = top + rows.length * rowH + 10
  const x = (v: number) => labelW + v * (W - labelW - right)

  return (
    <figure className="relative m-0">
      <div className="mb-2 flex flex-wrap gap-4 text-sm" aria-hidden>
        {modes.map((m) => (
          <span key={m.id} className="flex items-center gap-1.5">
            <svg width="12" height="12"><Mark shape={SHAPE[m.id]} cx={6} cy={6} r={5} fill={MODE_COLOR[m.id]} /></svg>
            {m.label}
          </span>
        ))}
      </div>
      <svg viewBox={`0 0 ${W} ${H}`} className="w-full" role="img" aria-label="Metric values with 95% intervals by retrieval mode; the same numbers are in the table below.">
        {[0, 0.25, 0.5, 0.75, 1].map((t) => (
          <g key={t}>
            <line x1={x(t)} x2={x(t)} y1={top - 8} y2={H - 6} stroke="var(--color-rule)" strokeWidth={1} />
            <text x={x(t)} y={top - 14} textAnchor="middle" fontSize={11} fill="var(--color-ink-2)">{t * 100}%</text>
          </g>
        ))}
        {rows.map((row, ri) => {
          const y0 = top + ri * rowH
          return (
            <g key={row.key}>
              <text x={0} y={y0 + 14} fontSize={13} fill="var(--color-ink)" fontWeight={700}>{row.label}</text>
              {modes.map((m, mi) => {
                const met = data[m.id]?.[row.key]?.value
                if (met?.value == null) return null
                const cy = y0 + 20 + mi * 16
                const text = `${m.label}: ${pct(met.value)}${met.low != null ? ` (95% interval ${pct(met.low)}–${pct(met.high)})` : ''}, n=${met.n}`
                return (
                  <g key={m.id} onMouseEnter={() => setTip({ x: x(met.value!), y: cy, text })} onMouseLeave={() => setTip(null)}>
                    {met.low != null && met.high != null && (
                      <line x1={x(met.low)} x2={x(met.high)} y1={cy} y2={cy} stroke={MODE_COLOR[m.id]} strokeWidth={2} strokeLinecap="round" />
                    )}
                    <Mark shape={SHAPE[m.id]} cx={x(met.value)} cy={cy} r={5} fill={MODE_COLOR[m.id]} />
                    <rect x={labelW} y={cy - 8} width={W - labelW - right} height={16} fill="transparent" />
                  </g>
                )
              })}
            </g>
          )
        })}
      </svg>
      {tip && (
        <div role="status" className="pointer-events-none absolute z-10 -translate-x-1/2 rounded bg-ink px-2 py-1 text-xs text-white shadow"
          style={{ left: `${(tip.x / W) * 100}%`, top: `calc(${(tip.y / H) * 100}% + 28px)` }}>
          {tip.text}
        </div>
      )}
    </figure>
  )
}

function Mark({ shape, cx, cy, r, fill }: { shape: string; cx: number; cy: number; r: number; fill: string }) {
  const ring = { fill, stroke: 'var(--color-sheet)', strokeWidth: 2 }
  if (shape === 'square') return <rect x={cx - r + 0.5} y={cy - r + 0.5} width={2 * r - 1} height={2 * r - 1} rx={1.5} {...ring} />
  if (shape === 'diamond') return <polygon points={`${cx},${cy - r - 1} ${cx + r + 1},${cy} ${cx},${cy + r + 1} ${cx - r - 1},${cy}`} {...ring} />
  if (shape === 'triangle') return <polygon points={`${cx},${cy - r - 1} ${cx + r + 0.5},${cy + r} ${cx - r - 0.5},${cy + r}`} {...ring} />
  return <circle cx={cx} cy={cy} r={r} {...ring} />
}
