import { useState } from 'react'
import { Download } from 'lucide-react'
import { apiBlob } from '../../api/client'
import { formatPeriod } from '../plans/planFormat'
import { AnalysisRanking } from './AnalysisResults'
import { RegionalDistribution } from './RegionalDistribution'
import type { PublishedCalculation } from './types'

export function PurchasingPowerReport({ report }: { report: PublishedCalculation }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const { calculation, recommendation, methodVersion } = report
  const publication = recommendation.publication
  async function download() {
    setBusy(true); setError('')
    try {
      const blob = await apiBlob('/analytics/recommendations/' + publication.planId + '/pdf')
      const url = URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = url; link.download = 'purchasing-power-' + publication.planId + '.pdf'
      document.body.append(link); link.click(); link.remove()
      window.setTimeout(() => URL.revokeObjectURL(url), 1000)
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Не удалось скачать отчёт. Повторите попытку.')
    } finally { setBusy(false) }
  }
  return <section className="panel plan-parameters analysis-section" aria-label="Отчёт о покупательной способности">
    <div className="plan-parameters-heading">
      <h2>Покупательная способность · {publication.regionName}</h2>
      <button type="button" className="button button-secondary" disabled={busy} onClick={() => void download()}>
        <Download size={16}/>{busy ? 'Формируем PDF…' : 'Скачать PDF'}
      </button>
    </div>
    {error && <div className="alert alert-error" role="alert">{error}</div>}
    <p className="analysis-author">Период плана: {formatPeriod(publication.periodStart, publication.periodEnd)}<br/>
      Период статистики: {formatPeriod(calculation.periodStart, calculation.periodEnd)} · Источник: {calculation.source === 'BELSTAT' ? 'Белстат' : 'Архивный набор без подтверждённого источника'}</p>
    <RegionalDistribution calculation={calculation} selectedRegionId={calculation.ranking.find(row => row.indicators.regionName === publication.regionName)?.indicators.regionId}/>
    <AnalysisRanking calculation={calculation} selectedRegionId={calculation.ranking.find(row => row.indicators.regionName === publication.regionName)?.indicators.regionId}/>
    <p className="analysis-method-note">Индекс отражает сравнительную оценку регионов по выбранной методике. Методика: {methodVersion}.</p>
  </section>
}
