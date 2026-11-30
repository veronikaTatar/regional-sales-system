import { render, screen, fireEvent } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { expect, it, vi } from 'vitest'
import { SalesAnalysisPage } from './AnalystPages'
vi.mock('../features/analytics/ShipmentAnalysis', () => ({ ShipmentAnalysis: () => <h2>Отгрузки предприятия</h2> }))
vi.mock('./AnalyticsPage', () => ({ AnalyticsPage: () => <h2>Сохранённые расчёты</h2> }))
it('opens purchasing power inside analytics and returns to shipment analysis', async () => {
  render(<MemoryRouter initialEntries={['/analytics']}><SalesAnalysisPage/></MemoryRouter>)
  expect(screen.getByRole('heading',{name:'Отгрузки предприятия'})).toBeInTheDocument()
  fireEvent.click(screen.getByRole('link',{name:'Покупательная способность'}))
  expect(await screen.findByRole('heading',{name:'Сохранённые расчёты'})).toBeInTheDocument()
  expect(screen.getByRole('heading',{name:'Аналитика сбыта'})).toBeInTheDocument()
  fireEvent.click(screen.getByRole('link',{name:'Отгрузки'}))
  expect(await screen.findByRole('heading',{name:'Отгрузки предприятия'})).toBeInTheDocument()
})
