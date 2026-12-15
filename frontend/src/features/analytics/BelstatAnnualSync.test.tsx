import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import { api } from '../../api/client'
import { BelstatAnnualSync } from './BelstatAnnualSync'
vi.mock('../../api/client', () => ({ api: vi.fn() }))
beforeEach(() => vi.clearAllMocks())
it.each(['http://belstat.gov.by/file.xlsx', 'https://example.com/file.xlsx', 'https://belstat.gov.by.evil.test/file.xlsx'])(
 'blocks an unofficial source %s and opens the advanced fields', url => {
  const { container } = render(<BelstatAnnualSync onLoaded={vi.fn()}/>)
  fireEvent.change(screen.getByLabelText('Таблица годовой зарплаты'), { target: { value: url } })
  fireEvent.click(screen.getByText('Загрузить набор с Белстата'))
  expect(screen.getByText('Укажите HTTPS-ссылку на официальный сайт Белстата')).toBeInTheDocument()
  expect(container.querySelector('details')).toHaveAttribute('open')
  expect(api).not.toHaveBeenCalled()
 })
it('downloads a complete set and notifies the page only after success', async () => {
 vi.mocked(api).mockResolvedValue({year:2025,regions:7});const loaded=vi.fn();render(<BelstatAnnualSync onLoaded={loaded}/>);
 fireEvent.click(screen.getByText('Загрузить набор с Белстата'));await waitFor(()=>expect(loaded).toHaveBeenCalledWith({year:2025,regions:7}));
 expect(api).toHaveBeenCalledWith('/analytics/statistics/annual/sync',{method:'POST',body:JSON.stringify({year:null,salaryUrl:'',turnoverUrl:'',populationUrl:''})})
})
it('reports offline failure without replacing saved data and permits retry', async () => {
 vi.mocked(api).mockRejectedValueOnce(new Error('Нет соединения')).mockResolvedValueOnce({year:2025,regions:7});const loaded=vi.fn();render(<BelstatAnnualSync onLoaded={loaded}/>);
 fireEvent.click(screen.getByText('Загрузить набор с Белстата'));expect(await screen.findByRole('alert')).toHaveTextContent('Ранее сохранённые данные не изменены');expect(loaded).not.toHaveBeenCalled();
 fireEvent.click(screen.getByText('Загрузить набор с Белстата'));await waitFor(()=>expect(loaded).toHaveBeenCalledOnce());
})
