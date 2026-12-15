import { fireEvent, render, screen, waitFor, within } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { api, ApiError } from '../../api/client'
import { PlanEconomics } from './PlanEconomics'
vi.mock('../../api/client', async original => ({ ...await original<typeof import('../../api/client')>(), api: vi.fn() }))
const props = { id: 2, version: 1, date: '2026-01-01', revenue: 107900n, target: '1000.00', budget: '750.00' }
const metrics = { revenue: '1079.00', cost: '700.00', gross: '379.00', margin: 35.13 }
const report = { positions: [{ sku: 'SP-001', values: metrics }], scenarios: [
  { name: 'Базовый прайс', values: { ...metrics, revenue: '1120.00' } },
  { name: 'Рекомендуемые цены', values: { ...metrics, revenue: '1097.60' } },
  { name: 'Проект плана', values: metrics },
] }
it('labels saved approval figures without offering a recalculation of the approved plan', async () => {
  vi.mocked(api).mockResolvedValue(report)
  render(<PlanEconomics {...props} approved/>)
  expect(await screen.findByText('700,00 BYN')).toBeVisible()
  expect(screen.getByText(/Экономическая оценка зафиксирована при утверждении/)).toBeVisible()
  fireEvent.click(screen.getByText('Сравнить с рекомендуемыми ценами'))
  expect(screen.getByRole('rowheader', { name: 'Утверждённый план' })).toBeInTheDocument()
})
it('explains missing historical economics without a misleading retry action', async () => {
  vi.mocked(api).mockRejectedValue(new ApiError(409, 'Историческая оценка не сохранена', 'PLAN_ECONOMICS_NOT_SAVED'))
  render(<PlanEconomics {...props} approved/>)
  expect(await screen.findByText('Историческая оценка не сохранена')).toHaveAttribute('role', 'status')
  expect(screen.queryByText('Повторить расчёт')).not.toBeInTheDocument()
  expect(screen.queryByText(/зафиксирована при утверждении/)).not.toBeInTheDocument()
})
it('automatically evaluates unsaved items in the totals and compares only two variants', async () => {
  vi.mocked(api).mockResolvedValue(report)
  const items = [{ productId: 7, plannedQuantity: '5', plannedUnitPrice: '5.00' }]
  render(<PlanEconomics {...props} items={items}/>)
  await waitFor(() => expect(screen.getByText('700,00 BYN')).toBeVisible())
  expect(screen.getByText('379,00 BYN')).toBeVisible()
  expect(screen.getAllByText('35,13 %')[0]).toBeVisible()
  expect(screen.getByText('Остаток бюджета: 50,00 BYN')).toBeVisible()
  expect(screen.getByText('Сравнить с рекомендуемыми ценами').closest('details')).not.toHaveAttribute('open')
  fireEvent.click(screen.getByText('Сравнить с рекомендуемыми ценами'))
  const table = screen.getByRole('table')
  expect(within(table).getAllByRole('row')).toHaveLength(3)
  expect(table).not.toHaveTextContent('Базовый прайс')
  expect(screen.queryByRole('img')).toBeNull()
  expect(api).toHaveBeenCalledExactlyOnceWith('/plans/2/economics', { method: 'POST', body: JSON.stringify({ version: 1, items }) })
})
it('reports missing costs and retries after a server error', async () => {
  const values = { revenue: '25.00', cost: null, gross: null, margin: null }
  vi.mocked(api).mockRejectedValueOnce(new Error('Ошибка расчёта')).mockResolvedValueOnce({
    positions: [{ sku: 'SP-007', values }], scenarios: [{ name: 'Проект плана', values }],
  })
  render(<PlanEconomics {...props}/>)
  expect(await screen.findByRole('alert')).toHaveTextContent('Ошибка расчёта')
  fireEvent.click(screen.getByText('Повторить расчёт'))
  expect(await screen.findByText(/Для части товаров отсутствует себестоимость/)).toBeVisible()
  expect(screen.getByText('Остаток бюджета: — BYN')).toBeVisible()
})
it('discards late responses and hides old economics immediately after quantity changes', async () => {
  let resolveOld!: (value: typeof report) => void
  vi.mocked(api).mockImplementationOnce(() => new Promise(resolve => { resolveOld = resolve }))
    .mockResolvedValueOnce({ ...report, scenarios: [{ name: 'Проект плана', values: { ...metrics, gross: '758.00' } }] })
  const items = [{ productId: 7, plannedQuantity: '5', plannedUnitPrice: '5.00' }]
  const { rerender } = render(<PlanEconomics {...props} items={items}/>)
  await waitFor(() => expect(api).toHaveBeenCalledTimes(1))
  rerender(<PlanEconomics {...props} items={[{ ...items[0], plannedQuantity: '10' }]}/>)
  expect(screen.queryByText('379,00 BYN')).toBeNull()
  expect(await screen.findByText('758,00 BYN')).toBeVisible()
  resolveOld(report)
  await waitFor(() => expect(screen.getByText('758,00 BYN')).toBeVisible())
  expect(screen.queryByText('379,00 BYN')).toBeNull()
  rerender(<PlanEconomics {...props} items={[]} disabled/>)
  expect(screen.queryByText('758,00 BYN')).toBeNull()
})
it('debounces changes and shows zero revenue and a negative gross without inventing a percentage', async () => {
  const zero = { revenue: '0.00', cost: '10.00', gross: '-10.00', margin: null }
  vi.mocked(api).mockResolvedValue({ positions: [{ sku: 'SP-001', values: zero }], scenarios: [{ name: 'Проект плана', values: zero }] })
  const { rerender } = render(<PlanEconomics {...props} revenue={0n} items={[{ productId: 1, plannedQuantity: '1', plannedUnitPrice: '0.00' }]}/>)
  rerender(<PlanEconomics {...props} revenue={0n} items={[{ productId: 1, plannedQuantity: '2', plannedUnitPrice: '0.00' }]}/>)
  expect(await screen.findByText('−10,00 BYN')).toBeVisible()
  expect(api).toHaveBeenCalledTimes(1)
  expect(screen.getByText(/есть позиции с выручкой ниже себестоимости/)).toBeVisible()
  expect(screen.queryByText('0 %')).toBeNull()
})
