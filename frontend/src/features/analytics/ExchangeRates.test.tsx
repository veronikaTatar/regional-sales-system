import { fireEvent, render, screen } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { ExchangeRates } from './ExchangeRates'
import { useResource } from '../../hooks/useResource'

vi.mock('../../hooks/useResource', () => ({ useResource: vi.fn() }))

it('uses the fetched currency scale and hides conversion when rates become unavailable', () => {
  const date = '2026-12-10'
  vi.useFakeTimers()
  vi.setSystemTime(new Date('2026-12-10T12:00:00Z'))
  const resource = {
    data: { date, rates: [
      { currencyCode: 'USD', currencyName: 'Доллар США', units: 1, rateByn: 3.25 },
      { currencyCode: 'RUB', currencyName: 'Российский рубль', units: 100, rateByn: 3.4567 },
    ] }, loading: false, error: '', apiError: null, refresh: vi.fn(),
  }
  vi.mocked(useResource).mockReturnValue(resource)
  try {
    const view = render(<ExchangeRates/>)
    fireEvent.change(screen.getByLabelText('Стоимость в иностранной валюте'), { target: { value: '1000,50' } })
    fireEvent.change(screen.getByLabelText('Валюта'), { target: { value: 'RUB' } })
    expect(screen.getByLabelText('Стоимость в белорусских рублях')).toHaveTextContent('34,58 BYN')
    fireEvent.change(screen.getByLabelText('Стоимость в иностранной валюте'), { target: { value: '-1' } })
    expect(screen.getByRole('alert')).toHaveTextContent('Введите неотрицательную стоимость')
    expect(screen.getByLabelText('Стоимость в белорусских рублях')).toHaveTextContent('— BYN')
    vi.mocked(useResource).mockReturnValue({ ...resource, error: 'Нет соединения' })
    view.rerender(<ExchangeRates/>)
    expect(screen.queryByLabelText('Стоимость в иностранной валюте')).not.toBeInTheDocument()
  } finally { vi.useRealTimers() }
})
