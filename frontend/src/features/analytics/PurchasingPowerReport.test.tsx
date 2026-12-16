import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { PurchasingPowerReport } from './PurchasingPowerReport'
import type { PublishedCalculation } from './types'
import { apiBlob } from '../../api/client'
vi.mock('../../api/client', () => ({ apiBlob: vi.fn() }))
const report: PublishedCalculation = {
  recommendation: { publication: { planId: 7, regionName: 'Витебская область', periodStart: '2026-11-01', periodEnd: '2026-11-30', publishedAt: '2026-10-28T10:00:00Z', author: 'Аналитик', source: 'BELSTAT', index: 0.05, text: 'Рекомендация' }, sharePercent: 2.67, priceAdjustmentPercent: -2.22 },
  methodVersion: 'v1', calculation: { source: 'BELSTAT', periodStart: '2025-01-01', periodEnd: '2025-12-31', refinancingRate: null, weights: {salary:40,retail:40,population:20}, averageIndex:0.5,
    ranking: [{ indicators: {regionId:1,regionCode:'BY-VI',regionName:'Витебская область',averageSalary:2400,incomePerCapita:null,retailPerCapita:5000,population:1000000}, index:0.05, sharePercent:2.67 },
      { indicators: {regionId:2,regionCode:'BY-HM',regionName:'Минск',averageSalary:3000,incomePerCapita:null,retailPerCapita:7000,population:2000000}, index:0.9, sharePercent:97.33 }] }
}
afterEach(() => { vi.restoreAllMocks(); vi.unstubAllGlobals() })
it('shows saved regional shares and indices and downloads the matching PDF with no client report values', async () => {
  const blob = new Blob(['%PDF-test'], {type:'application/pdf'})
  vi.mocked(apiBlob).mockResolvedValue(blob)
  const create = vi.fn(() => 'blob:report')
  vi.stubGlobal('URL', Object.assign(URL, {createObjectURL:create,revokeObjectURL:vi.fn()}))
  const click = vi.spyOn(HTMLAnchorElement.prototype,'click').mockImplementation(function(this: HTMLAnchorElement) {
    expect(this.download).toBe('purchasing-power-7.pdf')
    expect(this.href).toBe('blob:report')
  })
  render(<PurchasingPowerReport report={report}/>)
  expect(screen.getAllByRole('table')[0]).toHaveTextContent('0,9')
  expect(screen.getByText('97,33 %')).toBeInTheDocument()
  expect(screen.getByRole('img', { name: /Рекомендуемые доли регионов:/ })).toHaveAccessibleName(/Витебская область 2,67 %/)
  expect(screen.getByLabelText('Доли регионов').firstElementChild).toHaveTextContent('Минск')
  expect(screen.getAllByText('2,67 %')).toHaveLength(2)
  expect(screen.getByText(/не являются фактическими долями продаж/)).toBeInTheDocument()
  expect(screen.getAllByText(/Период статистики:/)[0]).toHaveTextContent('01.01.2025')
  fireEvent.click(screen.getByRole('button',{name:'Скачать PDF'}))
  await waitFor(() => expect(click).toHaveBeenCalledOnce())
  expect(apiBlob).toHaveBeenCalledWith('/analytics/recommendations/7/pdf')
  expect(create).toHaveBeenCalledWith(blob)
})
it('shows download errors and allows retry', async () => {
  vi.mocked(apiBlob).mockRejectedValue(new Error('Не удалось скачать отчёт'))
  render(<PurchasingPowerReport report={report}/>)
  fireEvent.click(screen.getByRole('button',{name:'Скачать PDF'}))
  expect(await screen.findByRole('alert')).toHaveTextContent('Не удалось скачать отчёт')
  expect(screen.getByRole('button',{name:'Скачать PDF'})).toBeEnabled()
})

it('labels archived data without presenting it as official', () => {
  render(<PurchasingPowerReport report={{ ...report, calculation: { ...report.calculation, source: 'TRAINING' } }}/>)
  expect(screen.getByText(/Источник: Архивный набор без подтверждённого источника/)).toBeVisible()
  expect(screen.queryByText(/Загруженная региональная статистика/)).not.toBeInTheDocument()
})
