import { useEffect, useState } from 'react'
import { api, ApiError } from '../../api/client'
import { formatPlanMoney } from './planFormat'
import { PlanRevenueSummary, type EconomicMetrics } from './PlanRevenueSummary'
type Line = { productId: number; plannedQuantity: string | null; plannedUnitPrice: string | null }
type Report = { positions: { sku: string; values: EconomicMetrics }[]
  scenarios: { name: string; values: EconomicMetrics }[] }
const percent = (n: number | null) => n === null ? '—' : n.toLocaleString('ru-BY', { maximumFractionDigits: 2 }) + ' %'

export function PlanEconomics({ id, version, items, disabled = false, date, revenue, target, budget, approved = false }: {
  id: number; version: number; items?: Line[]; disabled?: boolean; date: string
  revenue: bigint | null; target: string | null; budget: string | null; approved?: boolean
}) {
  const request = JSON.stringify({ version, items })
  const requestKey = id + ':' + request
  const [result, setResult] = useState<{ key: string; report?: Report; error?: string; unavailable?: boolean } | null>(null)
  const [retry, setRetry] = useState(0)
  useEffect(() => {
    if (disabled) return
    let current = true
    const timer = window.setTimeout(() => {
      void api<Report>('/plans/' + id + '/economics', { method: 'POST', body: request }).then(
        report => { if (current) setResult({ key: requestKey, report }) },
        cause => { if (current) setResult({ key: requestKey, error: cause instanceof Error ? cause.message : 'Не удалось оценить план',
          unavailable: cause instanceof ApiError && cause.code === 'PLAN_ECONOMICS_NOT_SAVED' }) },
      )
    }, 400)
    return () => { current = false; window.clearTimeout(timer) }
  }, [id, request, requestKey, disabled, retry])
  const current = !disabled && result?.key === requestKey ? result : null
  const report = current?.report
  const planned = report?.scenarios.find(s => s.name === 'Проект плана')
  const compared = report?.scenarios.filter(s => s.name === 'Проект плана' || s.name === 'Рекомендуемые цены')
    .sort((a, b) => Number(b.name === 'Проект плана') - Number(a.name === 'Проект плана'))
  const pending = !disabled && !current
  return <section className="plan-economics" aria-label="Итоги регионального плана">
    <PlanRevenueSummary revenue={revenue} target={target} economics={planned?.values ?? null} budget={budget} pending={pending}/>
    <p className="plan-comment">Суммы без НДС. {approved
      ? report ? 'Экономическая оценка зафиксирована при утверждении плана.' : 'Экономическая оценка утверждённого плана.'
      : 'Учитывается себестоимость товаров. Себестоимость и применимые цены на ' + date.split('-').reverse().join('.') + '.'}</p>
    {disabled && <p className="plan-comment">Для оценки затрат проверьте введённые позиции и актуальность плана.</p>}
    {pending && <p className="plan-comment" role="status">Обновляем экономические итоги…</p>}
    {current?.error && <p role={current.unavailable ? 'status' : 'alert'} className={current.unavailable ? 'plan-comment' : 'alert alert-error'}>{current.error}{' '}
      {!current.unavailable && <button type="button" className="text-button" onClick={() => { setResult(null); setRetry(value => value + 1) }}>Повторить расчёт</button>}</p>}
    {report && <>
      {report.positions.some(row => row.values.cost === null) && <p className="alert">Для части товаров отсутствует себестоимость. Итоговая себестоимость, валовой результат и его доля недоступны. Артикулы: {report.positions.filter(row => row.values.cost === null).map(row => row.sku).join(', ')}.</p>}
      {report.positions.some(p => p.values.gross?.startsWith('-')) && <p className="field-error">В проекте есть позиции с выручкой ниже себестоимости: {report.positions.filter(row => row.values.gross?.startsWith('-')).map(row => row.sku).join(', ')}.</p>}
      <details className="analysis-details"><summary>Сравнить с рекомендуемыми ценами</summary>
        <p>Количество товаров фиксировано. Сравнение не прогнозирует изменение спроса и не меняет цены проекта.</p>
        {compared?.some(s => s.values.revenue === null) && <p>Рекомендуемые цены недоступны: отсутствуют применимые цены или рекомендация аналитика.</p>}
        <div className="table-scroll"><table className="product-table">
          <thead><tr><th>Вариант</th><th>Выручка, BYN</th><th>Себестоимость, BYN</th><th>Валовой результат, BYN</th><th>Доля результата, %</th></tr></thead>
          <tbody>{compared?.map(s => <tr key={s.name}><th scope="row">{s.name === 'Проект плана' ? approved ? 'Утверждённый план' : 'Текущий проект' : s.name}</th>
            <td>{formatPlanMoney(s.values.revenue)}</td><td>{formatPlanMoney(s.values.cost)}</td>
            <td className={s.values.gross?.startsWith('-') ? 'field-error' : ''}>{formatPlanMoney(s.values.gross)}</td><td>{percent(s.values.margin)}</td>
          </tr>)}</tbody>
        </table></div>
      </details>
    </>}
  </section>
}
