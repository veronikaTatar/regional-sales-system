import { fireEvent, render, screen } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { AbcAnalysis, AbcResult, priorities, type AbcReport } from './AbcAnalysis'
import { useResource } from '../../hooks/useResource'

vi.mock('../../hooks/useResource', () => ({ useResource: vi.fn() }))
const report: AbcReport = {
  regionId: 7, regionName: 'Витебская область', period: { from: '2025-10-01', to: '2025-12-31' }, total: 100,
  rows: [
    { product: { productId: 1, sku: 'SP-001', name: 'Розетка', active: false, revenue: 70 }, grade: 'A', share: 70, cumulative: 70 },
    { product: { productId: 2, sku: 'SP-002', name: 'Вилка', active: true, revenue: 30 }, grade: 'A', share: 30, cumulative: 100 },
  ], groups: [{ grade: 'A', count: 2, revenue: 100, share: 100 }],
}

it('opens a three-month analysis for a plan and includes active priorities only', () => {
  vi.mocked(useResource).mockReturnValue({ data: report, loading: false, error: '', apiError: null, refresh: vi.fn() })
  const include = vi.fn()
  render(<AbcAnalysis region={{ id: 7, name: report.regionName }} planStart="2026-01-01" onInclude={include}/>)
  expect(screen.getByLabelText('Дата с')).toHaveValue('2025-10-01')
  expect(screen.getByLabelText('Дата по')).toHaveAttribute('max','2025-12-31')
  fireEvent.click(screen.getByText('Рассчитать ABC'))
  expect(useResource).toHaveBeenCalledWith('/analytics/abc?regionId=7&from=2025-10-01&to=2025-12-31')
  expect(screen.getByText('Подробности ABC-анализа').closest('details')).not.toHaveAttribute('open')
  fireEvent.click(screen.getByText('Подробности ABC-анализа'))
  expect(screen.getByRole('img', { name: /Парето/ })).toBeVisible()
  expect(screen.getByText('Неактивен')).toBeVisible()
  expect(priorities(report)).toEqual(['SP-002'])
  fireEvent.click(screen.getByText('Вставить обоснование и приложить расчёт'))
  expect(include).toHaveBeenCalledWith(report)
  fireEvent.change(screen.getByLabelText('Дата по'), {target:{value:'2025-12-20'}})
  expect(screen.queryByRole('img')).toBeNull()
})

it('explains partial periods and missing observations without displaying classes', () => {
  render(<AbcResult report={{ ...report, period: { from: '2025-10-02', to: '2025-10-15' }, rows: [], total: 0 }}/>)
  expect(screen.getByText('Выбран неполный календарный период.')).toBeVisible()
  expect(screen.getByRole('status')).toHaveTextContent('Недостаточно данных')
  expect(screen.queryByRole('table')).toBeNull()
})
