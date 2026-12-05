import { useState } from 'react'
import { api } from '../../api/client'
import { formatPeriod } from '../plans/planFormat'
import { indexFormat } from './AnalysisResults'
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
  return <details className="analysis-details"><summary>Устойчивость результата к изменению весов</summary>
    <p>Сравнение сценариев не изменяет опубликованный расчёт.</p>
    <button type="button" className="button button-secondary" disabled={disabled || busy} onClick={() => void compare()}>
      {busy ? 'Сравниваем сценарии…' : 'Анализ чувствительности'}</button>
    {error && <p className="alert alert-error" role="alert">{error}</p>}
    {report && selected && <>
      <h3>Чувствительность индекса · {selected.name}</h3>
      <p>{report.source === 'BELSTAT' ? 'Годовая статистика Белстата' : 'Архивный набор без подтверждённого источника'} · {formatPeriod(report.from, report.to)}</p>
      <p>Диапазон индекса {indexFormat.format(selected.minimum)}–{indexFormat.format(selected.maximum)}.
        {' '}{selected.stableRank ? 'Место во всех рассмотренных сценариях сохраняется' : 'Место в рейтинге меняется'}.</p>
      <p>Веса указаны в порядке «зарплата / товарооборот на жителя / население». Изменение места отсчитывается от базового сценария, плюс означает подъём.</p>
      <div className="table-scroll"><table className="product-table">
        <thead><tr><th>Сценарий / веса</th><th>Индекс</th><th>Место</th><th>Изменение места</th></tr></thead>
        <tbody>{selected.points.map((point, i) => <tr key={report.scenarios[i].name}>
          <th>{report.scenarios[i].name}<small className="cell-secondary">{label(report.scenarios[i].weights)}</small></th>
          <td>{indexFormat.format(point.index)}</td><td>{point.rank}</td><td>{signed.format(point.rankChange)}</td>
        </tr>)}</tbody>
      </table></div>
    </>}
  </details>
}
