import { formatPlanQuantity, normalizeDecimal } from './planFormat'
import type { PlanStockSnapshot } from './types'

function thousandths(value: string) {
  const [whole, fraction = ''] = value.split('.')
  return BigInt(whole) * 1000n + BigInt(fraction.padEnd(3, '0'))
}
function quantity(value: bigint) {
  return formatPlanQuantity(`${value / 1000n}.${String(value % 1000n).padStart(3, '0')}`)
}

export function stockQuantityCheck(snapshot: PlanStockSnapshot | null, productId: number, input: string, unit: string) {
  if (!snapshot?.stockDate) return null
  const date = snapshot.stockDate.split('-').reverse().join('.')
  const rows = snapshot.stocks.filter(row => row.productId === productId)
  if (!rows.length) return { shortage: false, message: `На ${date} остаток неизвестен: товара нет в срезе.` }
  const free = rows.reduce((sum, row) => sum + thousandths(row.availableQuantity), 0n)
  const normalized = normalizeDecimal(input, 11, 3)
  const required = normalized === null ? null : thousandths(normalized)
  const shortage = required !== null && required > free
  return { shortage, message: `Свободно: ${quantity(free)} ${unit} на ${date}.` +
    (shortage ? ` Не хватает ${quantity(required! - free)} ${unit}` : '') }
}
