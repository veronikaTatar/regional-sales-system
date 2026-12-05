import { formatCents, formatGoalProgress, formatPlanMoney, planCents } from './planFormat'

export type EconomicMetrics = { revenue: string | null; cost: string | null; gross: string | null; margin: number | null }
export function PlanRevenueSummary({ revenue, target, economics, budget, pending = false }: {
  revenue: bigint | null; target: string | null; economics?: EconomicMetrics | null; budget?: string | null; pending?: boolean
}) {
  const remaining = revenue === null || target === null ? null : planCents(target) - revenue
  const budgetLeft = budget == null || economics?.cost == null ? null : planCents(budget) - planCents(economics.cost)
  return <div aria-live="polite" className="plan-items-total">
    <strong>Плановая выручка: {revenue === null ? '—' : formatCents(revenue) + ' BYN'}</strong>
    {economics !== undefined && <dl className="plan-economic-metrics" aria-busy={pending}>
      <div><dt>Плановая себестоимость</dt><dd>{formatPlanMoney(economics?.cost ?? null)} BYN</dd></div>
      <div><dt>Валовой результат</dt><dd className={economics?.gross?.startsWith('-') ? 'field-error' : ''}>{formatPlanMoney(economics?.gross ?? null)} BYN</dd></div>
      <div><dt>Доля валового результата в выручке</dt><dd>{economics?.margin == null ? '—' : economics.margin.toLocaleString('ru-BY', { maximumFractionDigits: 2 }) + ' %'}</dd></div>
    </dl>}
    <span>Выполнение цели: {revenue === null ? '—' : formatGoalProgress(revenue, target)}</span>
    <span>До цели осталось: {remaining === null ? '—' : formatCents(remaining > 0n ? remaining : 0n) + ' BYN'}</span>
    {budget != null && <span className={budgetLeft !== null && budgetLeft < 0n ? 'field-error' : undefined}>
      {budgetLeft !== null && budgetLeft < 0n ? 'Превышение бюджета: ' + formatCents(-budgetLeft) : 'Остаток бюджета: ' + (budgetLeft === null ? '—' : formatCents(budgetLeft))} BYN
    </span>}
  </div>
}
