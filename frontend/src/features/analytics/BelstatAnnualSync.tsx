import { useState } from 'react'
import { ValidatedForm } from '../../components/ValidatedForm'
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
  return <ValidatedForm className="plan-parameters" onSubmit={event => { event.preventDefault(); if (!busy) void download() }}>
    <h3>Данные для расчёта покупательной способности</h3>
    <p className="plan-comment">Зарплата, общий розничный товарооборот и население семи регионов за общий завершённый год. Месячные сводки и курсы валют ниже используются отдельно.</p>
    <details className="analysis-details"><summary>Дополнительные параметры загрузки</summary>
      <label className="admin-field statistics-year">Год набора (пусто — последний общий)<input name="year" type="number" min="2016" max={new Date().getFullYear() - 1} value={year} disabled={busy} onChange={event => setYear(event.target.value)}/></label>
      <p className="plan-comment">Если Белстат изменил страницу публикации, укажите HTTPS-ссылки на официальные XLS/XLSX или страницы с годовыми таблицами. В книгах должны быть годы, регионы и единицы измерения. Поля можно оставить пустыми для автоматического поиска.</p>
      {([['salaryUrl', 'Таблица годовой зарплаты'], ['turnoverUrl', 'Таблица годового товарооборота'], ['populationUrl', 'Таблица населения на 1 января']] as const).map(([key, title]) =>
        <label className="admin-field" key={key}>{title}<input name={key} type="url" data-belstat-url="true" value={urls[key]} disabled={busy} placeholder="https://www.belstat.gov.by/…" onChange={event => setUrls(previous => ({ ...previous, [key]: event.target.value }))}/></label>)}
      <p className="plan-comment">Для годового набора за 2025 год нужны: средняя начисленная зарплата за весь 2025 год; общий розничный товарооборот за январь–декабрь 2025 года; население на 1 января 2025 года. Ссылки на отдельные месяцы зарплаты и на ИПЦ сюда не подходят.</p>
    </details>
    <button type="submit" className="button button-primary" disabled={busy}>{busy ? 'Загружаем официальный набор…' : 'Загрузить набор с Белстата'}</button>
    {error && <p className="alert alert-error" role="alert">{error} Ранее сохранённые данные не изменены.</p>}
    <p className="analysis-method-note">Для обновления нужен интернет у сервера приложения. После загрузки расчёт работает с сохранёнными данными без соединения с Белстатом.</p>
  </ValidatedForm>
}
