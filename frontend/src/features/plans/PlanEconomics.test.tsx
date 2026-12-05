import { fireEvent, render, screen } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { api } from '../../api/client'
import { PlanEconomics } from './PlanEconomics'
vi.mock('../../api/client', () => ({ api: vi.fn() }))

it('uses unsaved quantities and shows incomplete costs in the comparison and line detail', async () => {
  const values = { revenue:'25.00', cost:null, gross:null, margin:null }
  vi.mocked(api).mockResolvedValue({positions:[{sku:'SP-007',values}],
    scenarios:[{name:'Проект плана',values,goalPercent:25,grossDifference:null}]})
  const items = [{productId:7,plannedQuantity:'5',plannedUnitPrice:'5.00'}]
  render(<PlanEconomics id={2} version={1} items={items} date="2026-01-01"/>)
  fireEvent.click(screen.getByText('Оценить экономику плана'))
  expect(await screen.findByText(/Для части товаров отсутствует себестоимость/)).toBeVisible()
  fireEvent.click(screen.getByText('Расчёт по позициям проекта'))
  expect(screen.getByText('SP-007')).toBeVisible()
  expect(api).toHaveBeenCalledExactlyOnceWith('/plans/2/economics', {method:'POST',body:JSON.stringify({version:1,items})})
})
