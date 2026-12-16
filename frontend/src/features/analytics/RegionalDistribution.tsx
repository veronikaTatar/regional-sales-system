import type { Calculation } from './types'

const percent = new Intl.NumberFormat('ru-BY', { minimumFractionDigits: 2, maximumFractionDigits: 2 })
const colors: Record<string, string> = {
  'BY-HM': '#0d8b7c', 'BY-MI': '#416faf', 'BY-HO': '#d18b23',
  'BY-BR': '#865aa5', 'BY-HR': '#c95567', 'BY-VI': '#54883c', 'BY-MA': '#5c8493',
}

export function RegionalDistribution({ calculation, selectedRegionId }: {
  calculation: Calculation; selectedRegionId?: number
}) {
  const rows = calculation.ranking
    .filter(row => Number.isFinite(row.sharePercent) && row.sharePercent >= 0)
    .slice().sort((a, b) => b.sharePercent - a.sharePercent)
  const total = rows.reduce((sum, row) => sum + row.sharePercent, 0)
  const selected = rows.find(row => row.indicators.regionId === selectedRegionId)
  let cumulative = 0
  const segments = rows.map(row => {
    const start = cumulative
    cumulative += total > 0 ? row.sharePercent / total * 100 : 0
    return `${colors[row.indicators.regionCode] ?? '#687e91'} ${start}% ${cumulative}%`
  })

  return <section className="regional-distribution" aria-labelledby="regional-distribution-title">
    <h3 id="regional-distribution-title">Рекомендуемое распределение между регионами</h3>
    {total > 0 ? <div className="regional-distribution-layout">
      <div className="regional-distribution-ring" role="img"
        aria-label={'Рекомендуемые доли регионов: ' + rows.map(row => `${row.indicators.regionName} ${percent.format(row.sharePercent)} %`).join('; ')}
        style={{ background: `conic-gradient(${segments.join(', ')})` }}>
        <div className="regional-distribution-center">
          <strong>{percent.format(selected?.sharePercent ?? total)} %</strong>
          <span>{selected?.indicators.regionName ?? 'Все регионы'}</span>
        </div>
      </div>
      <ul className="regional-distribution-legend" aria-label="Доли регионов">
        {rows.map(row => <li key={row.indicators.regionId}>
          <span className="regional-distribution-marker" aria-hidden="true" style={{ backgroundColor: colors[row.indicators.regionCode] ?? '#687e91' }}/>
          <span>{row.indicators.regionName}</span><strong>{percent.format(row.sharePercent)} %</strong>
        </li>)}
      </ul>
    </div> : <p className="analysis-method-note">Нет данных для распределения долей регионов.</p>}
    <p className="analysis-method-note">Расчётные доли рекомендованы моделью и не являются фактическими долями продаж.</p>
  </section>
}
