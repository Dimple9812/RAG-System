import { fireEvent, render, screen } from '@testing-library/react'
import { describe, expect, it, vi } from 'vitest'
import AnswerText from './components/AnswerText'
import RetrievalTrace from './components/RetrievalTrace'
import { isMockRun, pct, usd } from './api'

describe('AnswerText', () => {
  it('turns valid citation markers into buttons and flags invalid ones', () => {
    const onCite = vi.fn()
    render(<AnswerText text={'Pods get `30` seconds [1][2]. Also [7].'} valid={new Set([1, 2])} onCite={onCite} />)
    fireEvent.click(screen.getByRole('button', { name: 'Source 2' }))
    expect(onCite).toHaveBeenCalledWith(2)
    expect(screen.getByText('[7?]')).toHaveAttribute('title', expect.stringContaining("wasn't given"))
    expect(screen.getByText('30').tagName).toBe('CODE')
  })

  it('renders list lines as a list', () => {
    render(<AnswerText text={'Steps:\n- one [1]\n- two'} valid={new Set([1])} onCite={() => {}} />)
    expect(screen.getAllByRole('listitem')).toHaveLength(2)
  })
})

describe('RetrievalTrace', () => {
  const chunk = (id: number, kw?: number, vec?: number) =>
    ({ chunkId: id, source: 's', title: `T${id}`, headingPath: 'h', content: 'c', score: 0, keywordRank: kw, vectorRank: vec })

  it('shows only the columns the mode used', () => {
    const { rerender } = render(<RetrievalTrace chunks={[chunk(1, 1)]} mode="keyword" cited={new Set([1])} active={null} onActive={() => {}} />)
    expect(screen.getByText('Keyword')).toBeInTheDocument()
    expect(screen.queryByText('Vector')).toBeNull()
    rerender(<RetrievalTrace chunks={[chunk(1, 3, 1), chunk(2, undefined, 2)]} mode="hybrid_rerank" cited={new Set()} active={null} onActive={() => {}} />)
    expect(screen.getByText('After re-rank')).toBeInTheDocument()
    expect(screen.getByRole('img')).toHaveAttribute('aria-label', expect.stringContaining('2 passages'))
  })
})

describe('helpers', () => {
  it('labels mock runs and formats numbers', () => {
    expect(isMockRun({ chatModel: 'mock-mini', embeddingModel: 'text-embedding-3-small' })).toBe(true)
    expect(isMockRun({ chatModel: 'gpt-5.4-mini', embeddingModel: 'text-embedding-3-small' })).toBe(false)
    expect(pct(0.8481)).toBe('84.8%')
    expect(pct(null)).toBe('–')
    expect(usd(0.0045)).toBe('$0.00450')
    expect(usd(1.2)).toBe('$1.200')
  })
})
