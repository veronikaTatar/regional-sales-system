import { ValidatedForm } from '../../components/ValidatedForm'
import { useState } from 'react'
import { Loading } from '../../components/Loading'
import { useResource } from '../../hooks/useResource'
import { formatPeriod } from '../plans/planFormat'
import { formatPrice } from '../products/catalogFormat'

type Region = { id: number; name: string }
export type AbcPeriod = { from: string; to: string }
type ProductSales = { productId: number; sku: string; name: string; active: boolean; revenue: number }
type Row = { product: ProductSales; grade: string; share: number; cumulative: number }
export type AbcReport = {
  regionId: number; regionName: string; period: AbcPeriod; total: number; rows: Row[]
  groups: { grade: string; count: number; revenue: number; share: number }[]
}
type Props = { region?: Region; planStart?: string; onInclude?: (report: AbcReport) => void }

function previousMonths(before: string) {
  const end = new Date(before.slice(0, 7) + '-01T00:00:00Z')
  const start = new Date(end)
  start.setUTCMonth(start.getUTCMonth() - 3)
  end.setUTCDate(0)
  return { from: start.toISOString().slice(0, 10), to: end.toISOString().slice(0, 10) }
}

export function AbcAnalysis(props: Props) {
  if (props.region) return <AbcFilters {...props} regions={[props.region]}/>
  return <RegionAnalysis/>
}

function RegionAnalysis() {
  const regions = useResource<Region[]>('/regions')
  if (regions.error) return <p role="alert">{regions.error}</p>
  if (!regions.data) return <Loading label="Загружаем регионы…"/>
  return <AbcFilters regions={regions.data}/>
}

function AbcFilters({ regions, region, planStart, onInclude }: Props & { regions: Region[] }) {
  const today = new Intl.DateTimeFormat('sv-SE', { timeZone: 'Europe/Minsk' }).format(new Date())
  const cutoff = planStart && planStart < today ? planStart : today
  const last = new Date(cutoff + 'T00:00:00Z')
  last.setUTCDate(last.getUTCDate() - 1)
  const max = last.toISOString().slice(0, 10)
  const [period, setPeriod] = useState(() => previousMonths(cutoff))
  const [regionId, setRegionId] = useState(String(region?.id ?? regions[0]?.id ?? ''))
  const [query, setQuery] = useState('')
  return <section className="panel plan-parameters analysis-section" aria-label="ABC-анализ ассортимента">
    <h2>ABC-анализ ассортимента</h2>
    <ValidatedForm className="shipment-analysis-fields" onSubmit={event => {
      event.preventDefault()
      setQuery(new URLSearchParams({ regionId, ...period }).toString())
    }}>
      {region ? <p>{region.name}</p> : <label className="admin-field">Регион
        <select required value={regionId} onChange={event => { setRegionId(event.target.value); setQuery('') }}>
          {regions.map(row => <option key={row.id} value={row.id}>{row.name}</option>)}
        </select></label>}
      <label className="admin-field">Дата с<input name="from" type="date" min="1000-01-01" required value={period.from} max={max}
        onChange={event => { setPeriod({ ...period, from: event.target.value }); setQuery('') }}/></label>
      <label className="admin-field">Дата по<input name="to" type="date" required value={period.to} min={period.from} max={max}
        onChange={event => { setPeriod({ ...period, to: event.target.value }); setQuery('') }}/></label>
      <button className="button button-primary">Рассчитать ABC</button>
    </ValidatedForm>
    {query && <LoadedResult key={query} query={query} onInclude={onInclude}/>}
  </section>
}

function LoadedResult({ query, onInclude }: { query: string; onInclude?: Props['onInclude'] }) {
  const result = useResource<AbcReport>('/analytics/abc?' + query)
  if (result.error) return <p className="alert alert-error" role="alert">{result.error}
    <button className="text-button" onClick={() => void result.refresh()}>Повторить</button></p>
  if (!result.data) return <Loading label="Рассчитываем ABC по отгрузкам…"/>
  const report = result.data
  return <><AbcResult report={report}/>
    {onInclude && report.rows.length > 0 && <button className="button button-secondary" onClick={() => onInclude(report)}>
      Вставить обоснование и приложить расчёт</button>}
  </>
}

export function priorities(report: AbcReport) {
  return report.rows.filter(row => row.grade === 'A' && row.product.active).map(row => row.product.sku)
}

export function AbcResult({ report }: { report: AbcReport }) {
  const { rows, period } = report
  const last = new Date(period.to + 'T00:00:00Z')
  last.setUTCDate(last.getUTCDate() + 1)
  return <>
    <p>{report.regionName} · {formatPeriod(period.from, period.to)}</p>
    {(!period.from.endsWith('-01') || last.getUTCDate() !== 1) && <p className="alert">Выбран неполный календарный период.</p>}
    <p className="plan-comment">Учтены зарегистрированные отгрузки с положительной выручкой по товару. Отсутствие отгрузок само по себе не подтверждает отсутствие спроса.</p>
    {!rows.length ? <p role="status">Недостаточно данных для ABC-анализа</p> : <>
      <p><strong>{formatPrice(report.total)} BYN без НДС</strong> · Товаров в анализе: {rows.length}</p>
      <dl className="analysis-metrics">{report.groups.map(group => <div key={group.grade}>
        <dt>Класс {group.grade} · позиций: {group.count}</dt>
        <dd>{formatPrice(group.revenue)} BYN · {formatPrice(group.share)} %</dd>
      </div>)}</dl>
      <div className="table-scroll"><table className="product-table">
        <thead><tr>{['Артикул', 'Товар', 'Выручка, BYN', 'Класс'].map(title => <th key={title}>{title}</th>)}</tr></thead>
        <tbody>{rows.map(({ product, grade }) => <tr key={product.productId}>
          <td>{product.sku}</td><td>{product.name}{!product.active && <small className="cell-secondary">Неактивен</small>}</td>
          <td>{formatPrice(product.revenue)}</td><td>{grade}</td>
        </tr>)}</tbody>
      </table></div>
      <details className="analysis-details"><summary>Подробности ABC-анализа</summary>
      <Pareto rows={rows}/>
      <div className="table-scroll"><table className="product-table"><thead><tr><th>Артикул</th><th>Доля, %</th><th>Накопленная доля, %</th></tr></thead>
        <tbody>{rows.map(row => <tr key={row.product.productId}><th>{row.product.sku}</th><td>{formatPrice(row.share)}</td><td>{formatPrice(row.cumulative)}</td></tr>)}</tbody>
      </table></div>
      <p className="plan-comment">Класс определяется по доле, накопленной до товара. При доле ниже 80 % товар входит в A, от 80 до 95 % — в B, от 95 % — в C. Поэтому фактические доли классов могут отличаться от 80/15/5.</p>
      </details>
    </>}
  </>
}

function Pareto({ rows }: { rows: Row[] }) {
  const step = 80
  const width = rows.length * step + 120
  const x = (i: number) => 70 + step * (i + 0.5)
  const y = (fraction: number) => 150 - 120 * fraction
  return <figure style={{ marginInline: 0 }}>
    <figcaption>Диаграмма Парето · столбцы — выручка в BYN, линия — накопленная доля</figcaption>
    <div className="table-scroll"><svg width={width} height="185" role="img" aria-label="Диаграмма Парето по товарам">
      {[0, 0.5, 1].map(f => <g key={f} fontSize="11" fill="currentColor">
        <line x1="70" x2={width - 48} y1={y(f)} y2={y(f)} stroke="#d7e2e4"/>
        <text x="66" y={y(f)} textAnchor="end">{formatPrice(rows[0].product.revenue * f)}</text>
        <text x={width - 44} y={y(f)}>{f * 100} %</text></g>)}
      {rows.map(({ product }, i) => <g key={product.productId}>
        <rect x={x(i) - 18} y={y(product.revenue / rows[0].product.revenue)} width="36"
          height={120 * product.revenue / rows[0].product.revenue} fill="#168879"><title>{product.sku} · {formatPrice(product.revenue)} BYN</title></rect>
        <text x={x(i)} y="171" textAnchor="middle" fontSize="11">{product.sku}</text></g>)}
      <polyline points={rows.map((row, i) => x(i) + ',' + y(row.cumulative / 100)).join(' ')} fill="none" stroke="#984615" strokeWidth="2"/>
      {rows.map((row, i) => <circle key={row.product.productId} cx={x(i)} cy={y(row.cumulative / 100)} r="3" fill="#984615"/>)}
    </svg></div>
  </figure>
}
