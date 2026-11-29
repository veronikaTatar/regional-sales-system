import { fireEvent, render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { expect, it, vi } from 'vitest'
import { useResource } from '../../hooks/useResource'
import { ShipmentAnalysis } from './ShipmentAnalysis'
vi.mock('../../hooks/useResource', () => ({ useResource: vi.fn(() => ({ data: null, loading: true, error: '', refresh: vi.fn() })) }))
it('allows shipment analysis beyond the preceding period of the plan', () => {
  render(<MemoryRouter><ShipmentAnalysis region={{ id: 1, name: 'Витебская область', from: '2026-10-01', to: '2026-10-31' }}/></MemoryRouter>)
  const from = screen.getByLabelText('Дата с')
  const to = screen.getByLabelText('Дата по')
  expect(from).not.toHaveAttribute('max')
  expect(to).not.toHaveAttribute('max')
  fireEvent.change(from, { target: { value: '2026-11-01' } })
  fireEvent.change(to, { target: { value: '2026-12-31' } })
  fireEvent.click(screen.getByRole('button', { name: 'Показать' }))
  expect(vi.mocked(useResource).mock.calls.map(call => call[0])).toContain('/shipments/summary?from=2026-11-01&to=2026-12-31&regionId=1')
  fireEvent.change(from, { target: { value: '2027-01-01' } })
  expect(screen.getByRole('button', { name: 'Показать' })).toBeDisabled()
})
