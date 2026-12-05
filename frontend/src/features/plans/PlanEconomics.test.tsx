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
  expect(screen.getByRole('img', { name: 'Сравнение ценовых вариантов' })).toBeVisible()
  fireEvent.click(screen.getByText('Изменения относительно базового прайса'))
  expect(screen.getByText(/Для нулевой базы процент не определён/)).toBeVisible()
  expect(api).toHaveBeenCalledExactlyOnceWith('/plans/2/economics', {method:'POST',body:JSON.stringify({version:1,items})})
})


it('displays server changes and retries after a failed calculation', async () => {
  const values = { revenue:'1079.00', cost:'700.00', gross:'379.00', margin:35.13 }
  vi.mocked(api).mockRejectedValueOnce(new Error('Ошибка расчёта')).mockResolvedValueOnce({
    positions:[], scenarios:[{name:'Проект плана',values,goalPercent:107.9,grossDifference:'-41.00',
      changes:{gross:{absolute:-41,relativePercent:-9.76}, margin:{absolute:-2.37,relativePercent:-6.32}}}],
  })
  render(<PlanEconomics id={2} version={1} date="2026-01-01"/>)
  fireEvent.click(screen.getByText('Оценить экономику плана'))
  expect(await screen.findByRole('alert')).toHaveTextContent('Ошибка расчёта')
  fireEvent.click(screen.getByText('Оценить экономику плана'))
  await screen.findByText('Сравнение ценовых вариантов', {selector:'h3'})
  fireEvent.click(screen.getByText('Изменения относительно базового прайса'))
  expect(screen.getByText('-9,76 %')).toBeVisible()
  expect(screen.getByText('-2,37 п.п.')).toBeVisible()
})
