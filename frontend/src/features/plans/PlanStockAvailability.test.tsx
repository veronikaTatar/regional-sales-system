import { render, screen } from '@testing-library/react'
import { describe, expect, it } from 'vitest'
import { PlanStockAvailability } from './PlanStockAvailability'

describe('PlanStockAvailability', () => {
  it('shows dated stock and reservations for the selected product only', () => {
    render(<PlanStockAvailability productId={11} unit="шт." loading={false} error="" snapshot={{
      stockDate: '2026-01-15', stocks: [
        { productId: 11, warehouse: 'Основной', quantity: '140', reservedQuantity: '135', availableQuantity: '5' },
        { productId: 11, warehouse: 'Магазин', quantity: '12', reservedQuantity: '2', availableQuantity: '10' },
        { productId: 12, warehouse: 'Другой', quantity: '90', reservedQuantity: '90', availableQuantity: '0' },
      ],
    }}/> )
    expect(screen.getByText(/Срез на 15\.01\.2026 · свободно по складам: 15 шт\./)).toBeInTheDocument()
    expect(screen.getByText('Основной')).toBeInTheDocument()
    expect(screen.getByText('Магазин')).toBeInTheDocument()
    expect(screen.queryByText('Другой')).not.toBeInTheDocument()
    expect(screen.getByText(/Отгрузки здесь автоматически не списываются/)).toBeInTheDocument()
  })

  it('does not treat a missing row as zero stock', () => {
    render(<PlanStockAvailability productId={11} unit="шт." loading={false} error="" snapshot={{
      stockDate: '2026-01-15', stocks: [],
    }}/>)
    expect(screen.getByText(/остаток неизвестен/)).toBeInTheDocument()
  })
})
