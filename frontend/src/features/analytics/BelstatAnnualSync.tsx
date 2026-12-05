import { useState } from 'react'
import { api } from '../../api/client'
import type { StatisticsImportResult } from './types'

export function BelstatAnnualSync({ onLoaded }: { onLoaded: (result: StatisticsImportResult) => void }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [year, setYear] = useState('')
  const [urls, setUrls] = useState({ salaryUrl: '', turnoverUrl: '', populationUrl: '' })
  async function download() {
    setBusy(true); setError('')
    try {
      onLoaded(await api<StatisticsImportResult>('/analytics/statistics/annual/sync', {
        method: 'POST', body: JSON.stringify({ year: year ? Number(year) : null, ...urls }),
      }))
    } catch (cause) { setError(cause instanceof Error ? cause.message : 'Не удалось загрузить годовой набор Белстата') }
    finally { setBusy(false) }
  }
  return <div className="plan-parameters">
    <h3>Данные для расчёта покупательной способности</h3>
    <p className="plan-comment">Зарплата, общий розничный товарооборот и население семи регионов за общий завершённый год. Месячные сводки и курсы валют ниже используются отдельно.</p>
    <details className="analysis-details"><summary>Дополнительные параметры загрузки</summary>
      <label className="admin-field statistics-year">Год набора (пусто — последний общий)<input type="number" min="2016" max={new Date().getFullYear() - 1} value={year} disabled={busy} onChange={event => setYear(event.target.value)}/></label>
      <p className="plan-comment">Если Белстат изменил страницу публикации, укажите HTTPS-ссылки на официальные XLS/XLSX или страницы с годовыми таблицами. В книгах должны быть годы, регионы и единицы измерения.</p>
      {([['salaryUrl', 'Таблица годовой зарплаты'], ['turnoverUrl', 'Таблица годового товарооборота'], ['populationUrl', 'Таблица населения на 1 января']] as const).map(([key, title]) =>
        <label className="admin-field" key={key}>{title}<input type="url" value={urls[key]} disabled={busy} placeholder="https://www.belstat.gov.by/…" onChange={event => setUrls(previous => ({ ...previous, [key]: event.target.value }))}/></label>)}
    </details>
    <button type="button" className="button button-primary" disabled={busy} onClick={() => void download()}>{busy ? 'Загружаем официальный набор…' : 'Загрузить набор с Белстата'}</button>
    {error && <p className="alert alert-error" role="alert">{error} Ранее сохранённые данные не изменены.</p>}
    <p className="analysis-method-note">Для обновления нужен интернет у сервера приложения. После загрузки расчёт работает с сохранёнными данными без соединения с Белстатом.</p>
  </div>
}
