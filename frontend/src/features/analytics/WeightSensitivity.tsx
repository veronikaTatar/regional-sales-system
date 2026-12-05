import { useState } from 'react'
import { api } from '../../api/client'
import { formatPeriod } from '../plans/planFormat'
import { indexFormat, indicatorFormat } from './AnalysisResults'
import type { StatisticsSource, Weights } from './types'

interface Point { index: number; share: number; rank: number; rankChange: number; priceAdjustment: number }
interface Report {
  source: StatisticsSource; from: string; to: string
  scenarios: { name: string; weights: Weights }[]
  regions: { id: number; name: string; minimum: number; maximum: number; stableRank: boolean; points: Point[] }[]
}
const signed = new Intl.NumberFormat('ru-BY', { signDisplay: 'exceptZero', maximumFractionDigits: 2 })
function label(w: Weights) { return [w.salary, w.retail, w.population].join('/') }

export function WeightSensitivity({ path, version, weights, regionId, disabled }: {
  path: string; version: number; weights: Weights; regionId: number; disabled: boolean
}) {
  const [report, setReport] = useState<Report | null>(null)
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const selected = report?.regions.find(row => row.id === regionId)
  async function compare() {
    setBusy(true); setError(''); setReport(null)
    try {
      setReport(await api<Report>(path + '/sensitivity', { method: 'POST', body: JSON.stringify({ version, weights }) }))
    } catch (e) { setError(e instanceof Error ? e.message : 'Не удалось сравнить сценарии') }
    finally { setBusy(false) }
  }
  return <section className="analysis-section">
    <button type="button" className="button button-secondary" disabled={disabled || busy} onClick={() => void compare()}>
      {busy ? 'Сравниваем сценарии…' : 'Анализ чувствительности'}</button>
    {error && <p className="alert alert-error" role="alert">{error}</p>}
    {report && selected && <>
      <h3>Чувствительность индекса · {selected.name}</h3>
      <p>{report.source === 'BELSTAT' ? 'Годовая статистика Белстата' : 'Условные учебные данные'} · {formatPeriod(report.from, report.to)}</p>
      <figure style={{ marginInline: 0 }}><figcaption>Индекс региона по сценариям (шкала от 0 до 1)</figcaption>
        {selected.points.map((point, i) => <div key={i}>
          <span>{label(report.scenarios[i].weights)} </span>
          <meter min={0} max={1} value={point.index} aria-label={report.scenarios[i].name} style={{width: 'min(45%, 25rem)'}}/>
          <strong> {indexFormat.format(point.index)}</strong>
        </div>)}
      </figure>
      <p>Диапазон индекса {indexFormat.format(selected.minimum)}–{indexFormat.format(selected.maximum)}.
        {' '}{selected.stableRank ? 'Место во всех рассмотренных сценариях сохраняется' : 'Место в рейтинге меняется'}.</p>
      <p>Веса указаны в порядке «зарплата / товарооборот на жителя / население». Изменение места отсчитывается от базового сценария, плюс означает подъём.</p>
      <div className="table-scroll"><table className="product-table">
        <thead><tr><th>Регион</th>{report.scenarios.map(s => <th key={s.name}>{s.name}<small className="cell-secondary">{label(s.weights)}</small></th>)}<th>Диапазон индекса</th></tr></thead>
        <tbody>{report.regions.map(region => <tr key={region.id}><th>{region.name}</th>{region.points.map((p, i) => <td key={i}>
          <strong>{indexFormat.format(p.index)}</strong><small className="cell-secondary">Место {p.rank} ({signed.format(p.rankChange)})</small>
          <small className="cell-secondary">Доля {indicatorFormat.format(p.share)} %</small>
          <small className="cell-secondary">К прайсу {signed.format(p.priceAdjustment)} %</small>
        </td>)}<td>{indexFormat.format(region.minimum)}–{indexFormat.format(region.maximum)}</td></tr>)}</tbody>
      </table></div>
    </>}
  </section>
}
