import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { PlanAnalysisForm } from './PlanAnalysisForm'
import { api } from '../../api/client'
import type { PlanSummary } from '../plans/types'
vi.mock('../../api/client', () => ({ api: vi.fn(), ApiError: class extends Error {} }))
vi.mock('./AbcAnalysis', () => ({ AbcAnalysis: () => null, priorities: () => [] }))
vi.mock('./WeightSensitivity', () => ({ WeightSensitivity: () => null }))
const plan = { id: 1, version: 3, regionId: 2, regionName: 'Витебская область' } as PlanSummary
const score = { indicators: { regionId: 2, regionName: 'Витебская область', averageSalary: 2000, retailPerCapita: 3000, population: 1000000 }, index: 0.05, sharePercent: 2.67 }
const calculation = { source: 'TRAINING', periodStart: '2026-01-01', periodEnd: '2026-01-31', weights: { salary: 40, retail: 40, population: 20 }, ranking: [score], averageIndex: 0.5 }
it('calculates with default weights, keeps advanced inputs closed and publishes a recommendation without a share', async () => {
  vi.mocked(api).mockResolvedValueOnce({ calculation, selected: score, priceAdjustmentPercent: -2.22 }).mockResolvedValueOnce(plan)
  const saved = vi.fn()
  render(<PlanAnalysisForm plan={plan} onSaved={saved} onReload={vi.fn()}/>)
  expect(screen.getByText('Дополнительные параметры методики').closest('details')).not.toHaveAttribute('open')
  fireEvent.click(screen.getByText('Рассчитать индекс'))
  await screen.findByRole('region', { name: 'Подготовка рекомендации' })
  expect(api).toHaveBeenNthCalledWith(1, '/plans/1/analysis/preview', { method: 'POST', body: JSON.stringify({ version: 3, weights: calculation.weights }) })
  expect(screen.queryByText('Рекомендуемая доля региона')).toBeNull()
  fireEvent.change(screen.getByLabelText('Заготовка рекомендации'), { target: { value: 'balanced' } })
  expect((screen.getByLabelText('Рекомендация для менеджера') as HTMLTextAreaElement).value).not.toContain('доля')
  fireEvent.click(screen.getByText('Сохранить и передать менеджеру'))
  await waitFor(() => expect(saved).toHaveBeenCalledWith(plan))
})
it('invalidates the preview after weights change and rejects invalid weights before sending', async () => {
  vi.mocked(api).mockResolvedValue({ calculation, selected: score, priceAdjustmentPercent: -2.22 })
  render(<PlanAnalysisForm plan={plan} onSaved={vi.fn()} onReload={vi.fn()}/>)
  fireEvent.click(screen.getByText('Рассчитать индекс'))
  await screen.findByRole('region', { name: 'Подготовка рекомендации' })
  fireEvent.click(screen.getByText('Дополнительные параметры методики'))
  fireEvent.change(screen.getByLabelText('Средняя зарплата, %'), { target: { value: '50' } })
  expect(screen.queryByRole('region', { name: 'Подготовка рекомендации' })).toBeNull()
  fireEvent.click(screen.getByText('Рассчитать индекс'))
  expect(screen.getByRole('alert')).toHaveTextContent('суммой 100 %')
  expect(api).toHaveBeenCalledTimes(1)
})
