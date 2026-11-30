import { useState } from 'react'
import { Download } from 'lucide-react'
import { apiBlob } from '../../api/client'
import { formatPeriod } from '../plans/planFormat'
import { indicatorFormat } from './AnalysisResults'
import type { PublishedCalculation } from './types'

const colors = ['#108c7d', '#4470af', '#cf8f2c', '#865fa6', '#c55b68', '#578b40', '#5d8596']

export function PurchasingPowerReport({ report }: { report: PublishedCalculation }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const { calculation, recommendation, methodVersion } = report
  const publication = recommendation.publication
  let total = 0
  const segments = calculation.ranking.map((row, index) => {
    const start = total
    total += row.sharePercent
    return `${colors[index % colors.length]} ${start}% ${total}%`
  })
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
      Период статистики: {formatPeriod(calculation.periodStart, calculation.periodEnd)} · Источник: {calculation.source === 'BELSTAT' ? 'Белстат' : 'Загруженная региональная статистика'}</p>
    <h3 className="power-chart-title">Рекомендуемое распределение между регионами</h3>
    <div className="power-chart-layout">
      <div className="power-donut" role="img" aria-label={'Рекомендуемые доли регионов: ' + calculation.ranking.map(row => row.indicators.regionName + ' — ' + indicatorFormat.format(row.sharePercent) + ' %').join('; ')}
        style={{ background: segments.length ? `conic-gradient(${segments.join(',')})` : undefined }}>
        <div className="power-donut-center"><strong>{indicatorFormat.format(recommendation.sharePercent)} %</strong><span>{publication.regionName}</span></div>
      </div>
      <ul className="power-chart-legend">{calculation.ranking.map((row, index) => <li key={row.indicators.regionId}>
        <span className="power-chart-dot" style={{ backgroundColor: colors[index % colors.length] }} aria-hidden="true"/>
        <span>{row.indicators.regionName}</span><strong>{indicatorFormat.format(row.sharePercent)} %</strong>
      </li>)}</ul>
    </div>
    <p className="analysis-method-note">Расчётные доли рекомендованы моделью и не являются фактическими долями продаж. Методика: {methodVersion}.</p>
  </section>
}
