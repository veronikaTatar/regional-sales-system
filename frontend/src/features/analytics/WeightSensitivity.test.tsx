import { fireEvent, render, screen } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { api } from '../../api/client'
import { WeightSensitivity } from './WeightSensitivity'
vi.mock('../../api/client', () => ({ api: vi.fn() }))

it('requests a comparison without publishing and labels the actual statistics period', async () => {
  const weights = { salary: 40, retail: 40, population: 20 }
  vi.mocked(api).mockResolvedValue({
    source: 'BELSTAT', from: '2024-01-01', to: '2024-12-31', scenarios: [{name:'Базовый',weights}],
    regions: [{id:2,name:'Витебская область',minimum:0.2,maximum:0.2,stableRank:true,
      points:[{rank:2,rankChange:0,index:0.2,share:15,priceAdjustment:-1}]}],
  })
  render(<WeightSensitivity path="/plans/1/analysis" version={3} weights={weights} regionId={2} disabled={false}/>)
  fireEvent.click(screen.getByText('Устойчивость результата к изменению весов'))
  fireEvent.click(screen.getByText('Анализ чувствительности'))
  expect(await screen.findByText(/Годовая статистика Белстата.*2024/)).toBeVisible()
  expect(screen.getByRole('table')).toHaveTextContent('0,2')
  expect(screen.queryByText(/Доля/)).not.toBeInTheDocument()
  expect(screen.getByText(/Место во всех рассмотренных сценариях сохраняется/)).toBeVisible()
  expect(api).toHaveBeenCalledExactlyOnceWith('/plans/1/analysis/sensitivity', {
    method:'POST', body:JSON.stringify({ version:3, weights }),
  })
})
