import { formatPlanQuantity } from './planFormat'
import type { PlanStockSnapshot } from './types'

export function PlanStockAvailability({ snapshot, loading, error, productId, unit }: {
  snapshot: PlanStockSnapshot | null
  loading: boolean
  error: string
  productId: number
  unit: string
}) {
  if (!snapshot) return <p className="plan-stock-note">{loading ? 'Загружаем остатки…' : error || 'Складской срез недоступен.'}</p>
  if (!snapshot.stockDate) return <p className="plan-stock-note">Складские остатки ещё не загружены.</p>
  const rows = snapshot.stocks.filter(row => row.productId === productId)
  const date = snapshot.stockDate.split('-').reverse().join('.')
  if (!rows.length) return <p className="plan-stock-note">На {date} товар отсутствует в загруженном срезе; его остаток неизвестен.</p>
  const total = rows.reduce((sum, row) => {
    const [whole, fractional = ''] = row.availableQuantity.split('.')
    return sum + BigInt(whole) * 1000n + BigInt(fractional.padEnd(3, '0').slice(0, 3))
  }, 0n)
  const totalText = `${total / 1000n}.${String(total % 1000n).padStart(3, '0')}`
  return <div className="plan-stock" aria-label={'Остатки товара на ' + date}>
    <p className="plan-stock-heading">Срез на {date} · свободно по складам: {formatPlanQuantity(totalText)} {unit}</p>
    <div className="plan-stock-scroll"><table>
      <thead><tr><th>Склад</th><th>Остаток</th><th>Резерв</th><th>Свободно</th></tr></thead>
      <tbody>{rows.map(row => <tr key={row.warehouse}>
        <td>{row.warehouse}</td><td>{formatPlanQuantity(row.quantity)} {unit}</td>
        <td>{formatPlanQuantity(row.reservedQuantity)} {unit}</td><td>{formatPlanQuantity(row.availableQuantity)} {unit}</td>
      </tr>)}</tbody>
    </table></div>
    <p className="plan-stock-note">Это наличие на дату среза, а не прогноз на период плана. Отгрузки здесь автоматически не списываются.</p>
  </div>
}
