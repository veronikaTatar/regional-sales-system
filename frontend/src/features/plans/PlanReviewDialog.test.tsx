import { beforeEach, expect, it, vi } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { api } from '../../api/client'
import { PlanReviewDialog } from './PlanReviewDialog'
import type { PlanSummary } from './types'
vi.mock('../../api/client', async original => ({ ...await original<typeof import('../../api/client')>(), api: vi.fn() }))
const plan: PlanSummary = { id: 7, version: 3, regionId: 1, regionName: 'Витебская область', manager: null,
  periodStart: '2026-01-01', periodEnd: '2026-01-31', status: 'IN_REVIEW', sentToManagerAt: null,
  targetRevenue: '1000', plannedRevenue: '900', validationNote: null }
beforeEach(() => {
  vi.clearAllMocks()
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', '') }
  HTMLDialogElement.prototype.close = function () { this.removeAttribute('open') }
})
it.each(['manager', 'analyst'])('returns the project to %s with a reason and current version', async recipient => {
  const saved = { ...plan, status: recipient === 'manager' ? 'REVISION' : 'AWAITING_ANALYSIS' } as PlanSummary
  vi.mocked(api).mockResolvedValue(saved)
  const onSaved = vi.fn().mockResolvedValue(undefined)
  render(<PlanReviewDialog plan={plan} decision="RETURN" onSaved={onSaved} onClose={vi.fn()}/> )
  const user = userEvent.setup()
  await user.selectOptions(screen.getByRole('combobox'), recipient)
  await user.type(screen.getByRole('textbox'), 'Уточните исходные данные')
  await user.click(screen.getByRole('button', { name: 'Вернуть на доработку' }))
  await waitFor(() => expect(onSaved).toHaveBeenCalledWith(saved))
  expect(JSON.parse(vi.mocked(api).mock.calls[0][1]?.body as string)).toEqual({
    version: 3, decision: recipient === 'manager' ? 'RETURN' : 'RETURN_ANALYSIS', reviewComment: 'Уточните исходные данные',
  })
})
it('requires an explanation when approving revenue below target', async () => {
  render(<PlanReviewDialog plan={plan} decision="APPROVE" onSaved={vi.fn()} onClose={vi.fn()}/> )
  const user = userEvent.setup()
  await user.type(screen.getByRole('textbox'), '   ')
  await user.click(screen.getByRole('button', { name: 'Утвердить' }))
  expect(screen.getByText('Укажите причину утверждения ниже цели')).toBeInTheDocument()
  expect(api).not.toHaveBeenCalled()
})
it('retains the dialog and shows server failure instead of reporting success', async () => {
  vi.mocked(api).mockRejectedValue(new Error('Утверждение недоступно: не хватает товара'))
  const onSaved = vi.fn()
  render(<PlanReviewDialog plan={{ ...plan, plannedRevenue: '1000' }} decision="APPROVE" onSaved={onSaved} onClose={vi.fn()}/> )
  await userEvent.setup().click(screen.getByRole('button', { name: 'Утвердить' }))
  expect(await screen.findByRole('alert')).toHaveTextContent('не хватает товара')
  expect(onSaved).not.toHaveBeenCalled()
  expect(screen.getByRole('button', { name: 'Утвердить' })).toBeEnabled()
})
