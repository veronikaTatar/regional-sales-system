import { fireEvent, render, screen } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import { api } from '../../api/client'
import { ShipmentEditor } from './ShipmentEditor'
vi.mock('../../api/client', async original => ({ ...await original<typeof import('../../api/client')>(), api: vi.fn() }))
beforeEach(() => {
  vi.clearAllMocks()
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', '') }
  HTMLDialogElement.prototype.close = function () { this.removeAttribute('open') }
})
it('limits the calendar to today and rejects a future date even on direct form submission', () => {
  render(<ShipmentEditor options={{ canRecord: true, regions: [{ id: 1, name: 'Витебская область' }],
    products: [{ id: 1, sku: 'SP-001', name: 'Розетка', unit: 'шт.', active: true }] }} onClose={vi.fn()} onSaved={vi.fn()}/> )
  const date=screen.getByLabelText('Дата отгрузки')
  const today=new Intl.DateTimeFormat('sv-SE', { timeZone: 'Europe/Minsk', dateStyle: 'short' }).format(new Date())
  expect(date).toHaveAttribute('max', today)
  expect(date).toHaveAttribute('title', 'Сегодня или раньше, по времени Беларуси')
  fireEvent.change(date, { target: { value: '2099-01-01' } })
  fireEvent.change(screen.getByLabelText('Товар'), { target: { value: '1' } })
  fireEvent.change(screen.getByLabelText('Количество'), { target: { value: '10' } })
  fireEvent.change(screen.getByLabelText('Цена единицы без НДС, BYN'), { target: { value: '5,45' } })
  fireEvent.submit(screen.getByRole('button', { name: 'Зарегистрировать' }).closest('form')!)
  expect(screen.getByText('Дата отгрузки не может быть позже сегодняшней')).toBeInTheDocument()
  expect(api).not.toHaveBeenCalled()
})
