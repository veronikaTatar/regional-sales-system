import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import { api } from '../../api/client'
import { PlanItemsEditor } from './PlanItemsEditor'
import type { PlanDetail } from './types'

vi.mock('../../api/client', async original => ({ ...await original<typeof import('../../api/client')>(), api: vi.fn() }))
vi.mock('../../hooks/useResource', () => ({ useResource: () => ({ data: null, loading: false, error: '' }) }))
vi.mock('./PlanEconomics', () => ({ PlanEconomics: () => null }))
beforeEach(() => vi.clearAllMocks())
const detail: PlanDetail = {
  plan: { id: 1, version: 2, regionId: 1, regionName: 'Минск', manager: null,
    periodStart: '2026-01-01', periodEnd: '2026-01-31', status: 'IN_PROGRESS',
    sentToManagerAt: null, targetRevenue: '100', plannedRevenue: '10', validationNote: null },
  budgetLimit: null, maxDiscountPercent: null, planningComment: null, reviewComment: null,
  approvedBy: null, approvedAt: null, canEditParameters: false, canEditItems: true,
  canReview: false, canAnalyze: false, canWithdraw: false, canSubmitSales: false,
  recommendation: null, previous: { from: '2025-12-01', to: '2025-12-31', revenue: '0' },
  actual: null, salesSubmission: null, planningCheck: null,
  items: [{ productId: 1, sku: 'SP-001', name: 'Розетка', unit: 'шт.', plannedQuantity: '1',
    plannedUnitPrice: '10.00', plannedAmount: '10', previous: { quantity: '0', revenue: '0' }, actual: null }],
  offers: [{ productId: 1, sku: 'SP-001', name: 'Розетка', unit: 'шт.', unitPrice: '10.00',
    fromHistory: false, priceListCode: null, suggestedUnitPrice: null }],
}
it('blocks an invalid item when requesting the plan check', () => {
  render(<PlanItemsEditor detail={detail} onSaved={vi.fn()} onReload={vi.fn()}/>)
  fireEvent.change(screen.getByLabelText('Количество SP-001'), { target: { value: '-1' } })
  fireEvent.click(screen.getByRole('button', { name: 'Проверить проект плана' }))
  expect(screen.getByText('Укажите положительное количество с точностью до трёх знаков')).toBeInTheDocument()
  expect(api).not.toHaveBeenCalled()
})
it('preserves the review action and version when submitting valid items', async () => {
  vi.mocked(api).mockResolvedValue(detail.plan)
  const saved = vi.fn()
  render(<PlanItemsEditor detail={detail} onSaved={saved} onReload={vi.fn()}/>)
  fireEvent.click(screen.getByRole('button', { name: 'Проверить проект плана' }))
  await waitFor(() => expect(saved).toHaveBeenCalledWith(detail.plan))
  expect(api).toHaveBeenCalledWith('/plans/1/items', { method: 'PUT', body: JSON.stringify({
    version: 2, submit: true, items: [{ productId: 1, plannedQuantity: '1', plannedUnitPrice: '10.00' }],
  }) })
})
