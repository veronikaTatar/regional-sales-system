import { AbcResult } from './AbcAnalysis'
import { Link } from 'react-router-dom'
import type { Calculation, Recommendation, StatisticsSource } from './types'

export const indexFormat = new Intl.NumberFormat('ru-BY', { minimumFractionDigits: 3, maximumFractionDigits: 6 })
export const indicatorFormat = new Intl.NumberFormat('ru-BY', { maximumFractionDigits: 2 })
export const publicationDate = new Intl.DateTimeFormat('ru-BY', { timeZone: 'Europe/Minsk', dateStyle: 'medium' })
const signedPercent = new Intl.NumberFormat('ru-BY', { maximumFractionDigits: 2, signDisplay: 'exceptZero' })

export function AnalysisSource({ source, periodStart }: { source: StatisticsSource; periodStart?: string }) {
  if (source === 'TRAINING') return <span className="mini-status analysis-source-label">Архивный расчёт</span>
  return <span className="mini-status analysis-source-label">{periodStart ? 'Белстат · ' + periodStart.slice(0, 4) : 'Белстат'}</span>
}

export function AnalysisMetrics({ index, rank, adjustment }: { index: number; rank?: number; adjustment: number }) {
  return <dl className="analysis-metrics">
    <div><dt>Индекс покупательной способности</dt><dd>{indexFormat.format(index)}</dd></div>
    {rank !== undefined && <div><dt>Место в рейтинге</dt><dd>{rank}</dd></div>}
    <div><dt>Ценовой ориентир к прайсу</dt><dd>{signedPercent.format(adjustment)} %</dd></div>
  </dl>
}

export function AnalysisRanking({ calculation, selectedRegionId }: { calculation: Calculation; selectedRegionId?: number }) {
  return <section className="panel catalog-panel analysis-section" aria-label="Сравнение регионов">
    <div className="plan-section-top">
      <h2>Сравнение регионов</h2>
      <AnalysisSource source={calculation.source} periodStart={calculation.periodStart}/>
    </div>
    <div className="table-scroll">
      <table className="product-table plan-list-table analysis-ranking">
        <thead><tr><th scope="col">Место</th><th scope="col">Регион</th><th scope="col">Индекс от 0 до 1</th></tr></thead>
        <tbody>{calculation.ranking.map(({ indicators, index }, position) => (
          <tr key={indicators.regionId} className={selectedRegionId === indicators.regionId ? 'analysis-selected-region' : undefined}>
            <td>{position + 1}</td><th scope="row">{indicators.regionName}</th>
            <td className="analysis-index-cell">
              <span className="analysis-index-track" aria-hidden="true"><span style={{ width: index * 100 + '%' }}/></span>
              {indexFormat.format(index)}
            </td>
          </tr>
        ))}</tbody>
      </table>
    </div>
    <details className="analysis-details"><summary>Исходные данные и методика</summary>
      <p>Период статистики: {calculation.periodStart.split('-').reverse().join('.')} — {calculation.periodEnd.split('-').reverse().join('.')}.</p>
      <div className="table-scroll"><table className="product-table">
        <thead><tr><th>Регион</th><th>Средняя зарплата, BYN</th><th>Оборот на жителя за период, BYN</th><th>Население, чел.</th></tr></thead>
        <tbody>{calculation.ranking.map(({ indicators: i }) => <tr key={i.regionId}>
          <th scope="row">{i.regionName}</th><td>{indicatorFormat.format(i.averageSalary)}</td>
          <td>{indicatorFormat.format(i.retailPerCapita)}</td><td>{indicatorFormat.format(i.population)}</td>
        </tr>)}</tbody>
      </table></div>
      <p className="analysis-method-note">Веса в процентах · зарплата {indicatorFormat.format(calculation.weights.salary)} · оборот на жителя {indicatorFormat.format(calculation.weights.retail)} · население {indicatorFormat.format(calculation.weights.population)}.<br/>
        Средний индекс {indexFormat.format(calculation.averageIndex)}.</p>
    </details>
  </section>
}

export function PlanRecommendation({ recommendation, linkToCalculation = false }: {
  recommendation: Recommendation
  linkToCalculation?: boolean
}) {
  const { publication, priceAdjustmentPercent } = recommendation
  return <section className="panel plan-parameters analysis-section" aria-label="Рекомендация аналитика">
    <div className="plan-parameters-heading"><h2>Рекомендация аналитика</h2><AnalysisSource source={publication.source}/></div>
    {publication.source === 'TRAINING' && <p className="alert" role="status">Этот архивный расчёт не подтверждён официальным набором показателей. Для обоснования плана загрузите данные Белстата и повторно подготовьте рекомендацию.</p>}
    <p className="analysis-author">{publication.author} · {publicationDate.format(new Date(publication.publishedAt))}</p>
    <AnalysisMetrics index={publication.index} adjustment={priceAdjustmentPercent}/>
    <p className="plan-comment">{publication.text}</p>
    {recommendation.abc && <details><summary>ABC-анализ к рекомендации</summary><AbcResult report={recommendation.abc}/></details>}
    {linkToCalculation && <Link className="text-button analysis-detail-link" to={'/analytics?plan=' + publication.planId}>Открыть сравнение регионов</Link>}
  </section>
}
