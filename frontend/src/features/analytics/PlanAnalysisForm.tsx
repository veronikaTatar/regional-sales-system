import { ValidatedForm } from '../../components/ValidatedForm'
import { WeightSensitivity } from './WeightSensitivity'
import { AbcAnalysis, priorities, type AbcPeriod } from './AbcAnalysis'
import { formatPeriod } from '../plans/planFormat'
import { useState } from 'react'
import type { FormEvent } from 'react'
import { Calculator, Send } from 'lucide-react'
import { api, ApiError } from '../../api/client'
import { normalizeDecimal, planCents } from '../plans/planFormat'
import type { PlanSummary } from '../plans/types'
import { AnalysisMetrics, AnalysisRanking, indexFormat, indicatorFormat } from './AnalysisResults'
import type { Estimate, Weights } from './types'

type AnalysisAction = 'preview' | 'publish'

const weightFields: { key: keyof Weights; label: string }[] = [
  { key: 'salary', label: 'Средняя зарплата, %' },
  { key: 'retail', label: 'Товарооборот на жителя, %' },
  { key: 'population', label: 'Население, %' },
]

export function PlanAnalysisForm({ plan, onSaved, onReload }: {
  plan: PlanSummary
  onSaved: (plan: PlanSummary) => Promise<void>
  onReload: () => Promise<void>
}) {
  const [weights, setWeights] = useState({ salary: '40', retail: '40', population: '20' })
  const [estimate, setEstimate] = useState<Estimate | null>(null)
  const [abcPeriod, setAbcPeriod] = useState<AbcPeriod | null>(null)
  const [insertedText, setInsertedText] = useState('')
  const [note, setNote] = useState('')
  const [busy, setBusy] = useState<AnalysisAction | null>(null)
  const [error, setError] = useState<{ action: AnalysisAction; message: string; stale?: boolean } | null>(null)
  const stale = !!error?.stale
  const values = [weights.salary, weights.retail, weights.population].map(value => normalizeDecimal(value, 3, 2))
  const total = values.every(value => value !== null)
    ? values.reduce<bigint>((sum, value) => sum + planCents(value ?? '0'), 0n) : null
  const valid = total === 10000n
  const path = '/plans/' + plan.id + '/analysis'
  const templates = estimate ? [
    { id: 'balanced', title: 'Сохранить текущий объём', text: `По региону ${plan.regionName} индекс покупательной способности составляет ${indexFormat.format(estimate.selected.index)}. Предлагаю сохранить базовый объём плана и уточнить количество по товарам с учётом отгрузок за сопоставимый период. Менеджеру следует проверить доступность товаров и применимые цены перед отправкой проекта.` },
    { id: 'growth', title: 'Рассмотреть увеличение', text: `По региону ${plan.regionName} индекс покупательной способности составляет ${indexFormat.format(estimate.selected.index)}. Предлагаю рассмотреть увеличение объёма по товарам с устойчивыми отгрузками. Конкретные позиции и количество нужно подтвердить по истории продаж и возможностям поставки. Менеджеру следует проверить лимит затрат и предельную скидку.` },
    { id: 'cautious', title: 'Осторожный план', text: `По региону ${plan.regionName} индекс покупательной способности составляет ${indexFormat.format(estimate.selected.index)}. Предлагаю формировать осторожный проект на основе фактических отгрузок. Увеличение количества и изменение цены по отдельным товарам следует обосновать данными о спросе и согласовать с ограничениями задания.` },
  ] : []

  async function save(event: FormEvent<HTMLFormElement>, action: AnalysisAction) {
    event.preventDefault()
    if (busy || stale) return
    setError(null)
    if (!valid) {
      setError({ action, message: 'Укажите три неотрицательных веса с суммой 100 %' })
      return
    }
    if (action === 'publish' && (!estimate || !note.trim())) {
      setError({ action, message: 'Выполните расчёт и добавьте вывод для менеджера' })
      return
    }
    const body = { version: plan.version, weights: { salary: Number(values[0]), retail: Number(values[1]), population: Number(values[2]) } }
    setBusy(action)
    try {
      if (action === 'preview') {
        setEstimate(await api<Estimate>(path + '/preview', { method: 'POST', body: JSON.stringify(body) }))
      } else {
        const updated = await api<PlanSummary>(path, {
          method: 'PUT', body: JSON.stringify({ ...body, abcPeriod, recommendationText: note.trim() }),
        })
        await onSaved(updated)
      }
    } catch (cause) {
      setError({ action, message: cause instanceof Error ? cause.message : 'Не удалось завершить действие.',
        stale: cause instanceof ApiError && cause.code === 'PLAN_CHANGED' })
    } finally {
      setBusy(null)
    }
  }

  const errorAlert = error && <div className="alert alert-error analysis-form-alert" role="alert">
    {error.message}{stale && <button type="button" className="text-button" onClick={() => void onReload()}>Обновить задание</button>}
  </div>

  return <>
    <section className="panel plan-parameters analysis-section" aria-labelledby="analysis-form-title">
      <div className="plan-parameters-heading"><h2 id="analysis-form-title">Расчёт покупательной способности</h2></div>
      <ValidatedForm className="analysis-form" noValidate onSubmit={event => void save(event, 'preview')}>
        <p className="plan-comment">Веса расчёта: зарплата — {weights.salary} %, товарооборот на жителя — {weights.retail} %, население — {weights.population} %.</p>
        <details className="analysis-details"><summary>Дополнительные параметры методики</summary>
        <fieldset className="analysis-weights" disabled={busy !== null || stale}>
          {weightFields.map(({ key, label }) => <label key={key} className="admin-field">
            {label}
            <input name={key} inputMode="decimal" maxLength={6} value={weights[key]} required onChange={event => {
              setWeights(previous => ({ ...previous, [key]: event.target.value }))
              setEstimate(null)
              setError(null)
            }}/>
          </label>)}
        </fieldset>
        <p className="analysis-weight-total" aria-live="polite">Сумма весов {total === null ? '—' : indicatorFormat.format(Number(total) / 100) + ' %'}</p>
        </details>
        {error?.action === 'preview' && errorAlert}
        <div className="analysis-actions">
          <button type="submit" className="button button-primary" disabled={busy !== null || stale}>
            <Calculator size={16} aria-hidden="true"/>{busy === 'preview' ? 'Рассчитываем…' : 'Рассчитать индекс'}
          </button>
        </div>
      </ValidatedForm>
      <WeightSensitivity key={values.join('/')} path={path} version={plan.version} regionId={plan.regionId}
        disabled={!valid || stale || busy !== null} weights={{salary: Number(values[0]), retail: Number(values[1]), population: Number(values[2])}}/>
    </section>
      <AbcAnalysis region={{ id: plan.regionId, name: plan.regionName }} planStart={plan.periodStart} onInclude={report => {
        const skus = priorities(report)
        const summary = 'ABC-анализ за ' + formatPeriod(report.period.from, report.period.to) + '. ' +
          (skus.length ? 'При формировании плана рассмотреть активные товары класса A: ' + skus.slice(0, 5).join(', ') + '.' : 'В классе A нет активных товаров.')
        const original = insertedText && note.endsWith(insertedText) ? note.slice(0, -insertedText.length) : note
        const revised = [original.trim(), summary].filter(Boolean).join('\n')
        if (revised.length > 2000) {
          setError({ action: 'publish', message: 'Сократите рекомендацию, чтобы добавить обоснование ABC.' })
          return
        }
        setNote(revised)
        setInsertedText(summary)
        setAbcPeriod(report.period)
        setError(null)
      }}/>
    {estimate && <>
      <section className="panel plan-parameters analysis-section" aria-label="Результат расчёта по региону плана">
        <div className="plan-parameters-heading"><h2>{plan.regionName}</h2></div>
        <AnalysisMetrics index={estimate.selected.index} rank={estimate.calculation.ranking.findIndex(row => row.indicators.regionId === plan.regionId) + 1} adjustment={estimate.priceAdjustmentPercent}/>
      </section>
      <AnalysisRanking calculation={estimate.calculation} selectedRegionId={plan.regionId}/>
      <section className="panel plan-parameters analysis-section" aria-label="Подготовка рекомендации">
        <ValidatedForm className="analysis-form" onSubmit={event => void save(event, 'publish')}>
          <label className="admin-field">
            Заготовка рекомендации
            <select defaultValue="" onChange={event => {
              const selected = templates.find(template => template.id === event.target.value)
              if (selected) setNote(selected.text)
            }} disabled={busy !== null || stale}>
              <option value="">Выберите заготовку</option>
              {templates.map(template => <option key={template.id} value={template.id}>{template.title}</option>)}
            </select>
          </label>
          <p className="plan-comment">Проверьте вывод по отгрузкам и уточните товары, количество и причины изменения перед отправкой.</p>
          <label className="admin-field">
            Рекомендация для менеджера
            <textarea className="product-description" name="recommendationText" placeholder="Укажите, по каким товарам стоит изменить объём или цену"
              rows={4} maxLength={2000} required value={note} onChange={event => setNote(event.target.value)} disabled={busy !== null || stale}/>
          </label>
          {abcPeriod && <p>Приложен ABC-анализ за {formatPeriod(abcPeriod.from, abcPeriod.to)}. <button type="button" className="text-button"
            onClick={() => setAbcPeriod(null)}>Убрать приложение</button></p>}
          {error?.action === 'publish' && errorAlert}
          <div className="analysis-actions analysis-actions-end">
            <button type="submit" className="button button-primary" disabled={busy !== null || stale}>
              <Send size={16} aria-hidden="true"/>{busy === 'publish' ? 'Передаём…' : 'Сохранить и передать менеджеру'}
            </button>
          </div>
        </ValidatedForm>
      </section>
    </>}
  </>
}
