import { formatCents, formatGoalProgress, planCents } from './planFormat'

export function PlanRevenueSummary({ revenue, target }: { revenue: bigint | null; target: string | null }) {
  const remaining = revenue === null || target === null ? null : planCents(target) - revenue
  return <div aria-live="polite" className="plan-items-total">
    <strong>Плановая выручка: {revenue === null ? '—' : formatCents(revenue) + ' BYN'}</strong>
    <span>Выполнение цели: {revenue === null ? '—' : formatGoalProgress(revenue, target)}</span>
    <span>До цели осталось: {remaining === null ? '—' : formatCents(remaining > 0n ? remaining : 0n) + ' BYN'}</span>
  </div>
}
