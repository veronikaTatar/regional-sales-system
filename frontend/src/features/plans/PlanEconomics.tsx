import { useState } from 'react'
import { api } from '../../api/client'
import { formatPlanMoney } from './planFormat'
type Line = { productId: number; plannedQuantity: string | null; plannedUnitPrice: string | null }
type Metrics = { revenue: string | null; cost: string | null; gross: string | null; margin: number | null }
type Report = { positions: { sku: string; values: Metrics }[]
  scenarios: { name: string; values: Metrics; goalPercent: number | null; grossDifference: string | null }[] }
const percent = (n: number | null) => n === null ? '—' : n.toLocaleString('ru-BY', { maximumFractionDigits: 2 }) + ' %'
function Amounts({ values }: { values: Metrics }) {
  return <><td>{formatPlanMoney(values.revenue)}</td><td>{formatPlanMoney(values.cost)}</td>
    <td className={values.gross?.startsWith('-') ? 'field-error' : ''}>{formatPlanMoney(values.gross)}</td><td>{percent(values.margin)}</td></>
}
const columns = ['Плановая выручка', 'Плановая себестоимость', 'Валовой результат по себестоимости товаров', 'Доля валового результата в выручке, %']
export function PlanEconomics({ id, version, items, disabled = false, date }: {
  id: number; version: number; items?: Line[]; disabled?: boolean; date: string
}) {
  const [report, setReport] = useState<Report | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  async function calculate() {
    setBusy(true); setReport(null); setError('')
    try {
      setReport(await api<Report>('/plans/' + id + '/economics', { method: 'POST', body: JSON.stringify({ version, items }) }))
    } catch (e) { setError(e instanceof Error ? e.message : 'Не удалось оценить план') }
    finally { setBusy(false) }
  }
  return <section className="plan-parameters analysis-section" aria-label="Экономическая оценка">
    <button type="button" className="button button-secondary" disabled={disabled || busy} onClick={() => void calculate()}>
      {busy ? 'Выполняется расчёт…' : 'Оценить экономику плана'}</button>
    {error && <p role="alert" className="alert alert-error">{error}</p>}
    {report && <>
      <h3>Сравнение ценовых вариантов</h3>
      <p>Суммы в BYN без НДС. Количества одинаковы во всех вариантах. Цены и себестоимость подобраны на {date.split('-').reverse().join('.')} по доступным данным.</p>
      {report.positions.some(row => row.values.cost === null) && <p className="alert">Для части товаров отсутствует себестоимость. Итоговая себестоимость, валовой результат и его доля недоступны.</p>}
      {report.scenarios.some(row => row.values.revenue === null) && <p>Для ценового варианта с прочерком отсутствуют применимые цены или рекомендация.</p>}
      <div className="table-scroll"><table className="product-table"><thead><tr><th>Вариант</th>{columns.map(col => <th key={col}>{col}</th>)}
        <th>Достижение цели, %</th><th>Разница валового результата к прайсу, BYN</th></tr></thead>
        <tbody>{report.scenarios.map(s => <tr key={s.name}><th>{s.name}</th><Amounts values={s.values}/>
          <td>{percent(s.goalPercent)}</td><td>{formatPlanMoney(s.grossDifference)}</td></tr>)}</tbody>
      </table></div>
      {report.positions.some(p => p.values.gross?.startsWith('-')) && <p className="field-error">В проекте есть позиции с выручкой ниже себестоимости.</p>}
      <details><summary>Расчёт по позициям проекта</summary><div className="table-scroll"><table className="product-table">
        <thead><tr><th>Артикул</th>{columns.map(col => <th key={col}>{col}</th>)}</tr></thead>
        <tbody>{report.positions.map(p => <tr key={p.sku}><th>{p.sku}</th><Amounts values={p.values}/></tr>)}</tbody>
      </table></div></details>
    </>}
  </section>
}
