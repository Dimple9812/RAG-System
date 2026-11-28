import { Fragment } from 'react'

/** Renders an answer with [n] markers as small superscript buttons, plus simple `code` and list formatting. */
export default function AnswerText({ text, valid, onCite }: { text: string; valid: Set<number>; onCite: (n: number) => void }) {
  const lines = text.split('\n')
  return (
    <div className="space-y-3 font-serif text-[1.13rem] leading-[1.7]">
      {group(lines).map((block, bi) =>
        block.list ? (
          <ul key={bi} className="list-disc space-y-1 pl-6">
            {block.lines.map((l, i) => <li key={i}>{inline(l.replace(/^\s*([-*]|\d+\.)\s+/, ''), valid, onCite)}</li>)}
          </ul>
        ) : (
          <p key={bi}>{inline(block.lines.join(' '), valid, onCite)}</p>
        ),
      )}
    </div>
  )
}

function group(lines: string[]) {
  const out: { list: boolean; lines: string[] }[] = []
  for (const l of lines) {
    if (!l.trim()) continue
    const list = /^\s*([-*]|\d+\.)\s+/.test(l)
    const last = out[out.length - 1]
    if (last && last.list === list && list) last.lines.push(l)
    else out.push({ list, lines: [l] })
  }
  return out
}

function inline(s: string, valid: Set<number>, onCite: (n: number) => void) {
  return s.split(/(\[\d{1,2}(?:\s*,\s*\d{1,2})*\]|`[^`]+`)/g).map((part, i) => {
    const cite = part.match(/^\[(.+)\]$/)
    if (cite) {
      return (
        <Fragment key={i}>
          {cite[1].split(',').map((x) => Number(x.trim())).map((n) => valid.has(n) ? (
            <button key={n} type="button" className="cite rounded px-0.5 font-semibold text-kube hover:bg-mark" onClick={() => onCite(n)}
              aria-label={`Source ${n}`}>[{n}]</button>
          ) : (
            <span key={n} className="cite text-alert" title="The model cited a passage it wasn't given">[{n}?]</span>
          ))}
        </Fragment>
      )
    }
    if (part.startsWith('`') && part.endsWith('`') && part.length > 2) {
      return <code key={i} className="rounded bg-paper px-1 font-sans text-[0.9em]">{part.slice(1, -1)}</code>
    }
    return <Fragment key={i}>{part}</Fragment>
  })
}
