import { expect, it } from 'vitest'
import { stockQuantityCheck } from './stockQuantityCheck'

const snapshot = { stockDate: '2026-11-15', stocks: [
  { productId: 11, warehouse: 'Основной', quantity: '10', reservedQuantity: '7', availableQuantity: '3' },
  { productId: 11, warehouse: 'Магазин', quantity: '3', reservedQuantity: '1', availableQuantity: '2' },
] }
it('rechecks as quantity changes, sums warehouses and accepts equality', () => {
  expect(stockQuantityCheck(snapshot, 11, '10', 'шт.')).toEqual({ shortage: true,
    message: 'Свободно: 5 шт. на 15.11.2026. Не хватает 5 шт.' })
  expect(stockQuantityCheck(snapshot, 11, '5', 'шт.')?.shortage).toBe(false)
  expect(stockQuantityCheck(snapshot, 11, '5,001', 'шт.')?.message).toContain('Не хватает 0,001 шт.')
  expect(stockQuantityCheck(snapshot, 11, '', 'шт.')?.shortage).toBe(false)
})
it('does not treat missing information as zero availability', () => {
  expect(stockQuantityCheck(null, 11, '10', 'шт.')).toBeNull()
  expect(stockQuantityCheck(snapshot, 12, '10', 'шт.')?.message).toContain('остаток неизвестен')
})
