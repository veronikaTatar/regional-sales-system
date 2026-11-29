import { useState } from 'react'
import { Download, Search, Upload } from 'lucide-react'
import { apiBlob } from '../api/client'
import { Loading } from '../components/Loading'
import { XlsxImportDialog } from '../components/XlsxImportDialog'
import { formatPlanMoney, formatPlanQuantity } from '../features/plans/planFormat'
import { useResource } from '../hooks/useResource'
import { formatCatalogDate as date } from '../features/products/catalogFormat'
import { PageHeading } from './WorkspacePages'
import '../features/administration/administration.css'
import './internal-data.css'

type Kind = 'costs' | 'stocks'
type Cost = { sku: string; name: string; unit: string; unitCost: string; validFrom: string }
type Stock = { warehouse: string; sku: string; name: string; unit: string; quantity: string; reservedQuantity: string; availableQuantity: string }
type ImportEntry = { id: number; kind: 'COSTS' | 'STOCKS'; filename: string; importedAt: string; importedBy: string; rowCount: number; snapshotDate: string | null }
type Overview = { costs: Cost[]; stockDate: string | null; stocks: Stock[]; history: ImportEntry[] }
type ImportResult = { rows: number; stockDate: string | null }
const timestamp = new Intl.DateTimeFormat('ru-BY', { timeZone: 'Europe/Minsk', dateStyle: 'short', timeStyle: 'short' })

export function InternalDataPage() {
  const resource = useResource<Overview>('/internal-data', true)
  const [tab, setTab] = useState<Kind | 'history'>('costs')
  const [query, setQuery] = useState('')
  const [importing, setImporting] = useState<Kind | null>(null)
  const [notice, setNotice] = useState('')
  const [error, setError] = useState('')
  const [downloading, setDownloading] = useState<Kind | null>(null)
  const search = query.trim().toLocaleLowerCase('ru')
  const matches = (row: { sku: string; name: string }) => [row.sku, row.name].some(v => v.toLocaleLowerCase('ru').includes(search))
  const costs = (resource.data?.costs ?? []).filter(matches)
  const stocks = (resource.data?.stocks ?? []).filter(row => matches(row) || row.warehouse.toLocaleLowerCase('ru').includes(search))

  async function template(kind: Kind) {
    setDownloading(kind)
    setError('')
    try {
      const blob = await apiBlob('/internal-data/' + kind + '/template')
      const url = URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = url
      link.download = kind === 'costs' ? 'product_costs.xlsx' : 'stock_balances.xlsx'
      link.click()
      URL.revokeObjectURL(url)
    } catch (cause) { setError(cause instanceof Error ? cause.message : 'Не удалось скачать шаблон.') }
    finally { setDownloading(null) }
  }

  function imported(result: ImportResult) {
    setNotice('Загружено строк: ' + result.rows + (result.stockDate ? '. Дата среза: ' + date(result.stockDate) : '') + '.')
    setTab(importing ?? 'costs')
    setQuery('')
    setImporting(null)
    void resource.refresh()
  }

  return <>
    <PageHeading title="Внутренние данные" subtitle="Себестоимость продукции и складские остатки для проверки региональных планов."/>
    {notice && <p className="alert admin-success" role="status">{notice}</p>}
    {(error || resource.error) && <p className="alert alert-error" role="alert">{error || resource.error}
      {resource.error && <button type="button" className="text-button" onClick={() => void resource.refresh()}>Повторить</button>}</p>}
    <div className="internal-data-imports">
      {(['costs', 'stocks'] as const).map(kind => <section className="panel internal-data-card" key={kind}>
        <h2>{kind === 'costs' ? 'Себестоимость продукции' : 'Складские остатки'}</h2>
        <p>{kind === 'costs'
          ? 'Себестоимость единицы без НДС в BYN и дата начала действия. Повторный импорт обновляет совпадающие артикул и дату.'
          : 'Полный срез всех складов на одну дату. Свободно = остаток − резерв. Повторный импорт полностью заменяет срез за эту дату.'}</p>
        <div className="product-page-actions">
          <button className="button button-primary" type="button" onClick={() => { setError(''); setNotice(''); setImporting(kind) }}>
            <Upload size={16}/>Загрузить XLSX
          </button>
          <button className="button button-secondary" type="button" disabled={downloading !== null} onClick={() => void template(kind)}>
            <Download size={16}/>{downloading === kind ? 'Готовим…' : 'Скачать шаблон'}
          </button>
        </div>
      </section>)}
    </div>
    <p className="internal-data-help">Изменение данных доступно только через импорт XLSX. Артикулы должны существовать в каталоге.
      Если файл содержит ошибки, ни одна строка не сохраняется. Проверка наличия по срезу не резервирует и не списывает товары.</p>
    <nav className="workspace-tabs internal-data-tabs" aria-label="Внутренние данные">
      {([{ id: 'costs', title: 'Себестоимость' }, { id: 'stocks', title: 'Остатки и резервы' }, { id: 'history', title: 'История импорта' }] as const)
        .map(item => <button key={item.id} type="button" aria-pressed={tab === item.id}
          className={tab === item.id ? 'workspace-tab active' : 'workspace-tab'} onClick={() => { setTab(item.id); setQuery('') }}>{item.title}</button>)}
    </nav>
    {resource.loading && !resource.data ? <Loading label="Загружаем внутренние данные…"/> : <section className="panel catalog-panel internal-data-table">
      <div className="internal-data-toolbar">
        <h2>{tab === 'costs' ? 'Себестоимость по датам действия' : tab === 'stocks'
          ? 'Последний складской срез' + (resource.data?.stockDate ? ' · ' + date(resource.data.stockDate) : '') : 'Последние 20 загрузок'}</h2>
        {tab !== 'history' && <label className="search-input"><Search size={17}/><input aria-label="Поиск по артикулу и наименованию" type="search" value={query}
          onChange={event => setQuery(event.target.value)} placeholder={tab === 'stocks' ? 'Артикул, товар или склад' : 'Артикул или товар'}/></label>}
      </div>
      {tab === 'costs' && <div className="table-scroll"><table className="product-table">
        <thead><tr><th>Артикул</th><th>Товар</th><th>Ед. изм.</th><th>Себестоимость без НДС, BYN</th><th>Действует с</th></tr></thead>
        <tbody>{costs.map(row => <tr key={row.sku + row.validFrom}><td>{row.sku}</td><td>{row.name}</td><td>{row.unit}</td>
          <td>{formatPlanMoney(row.unitCost)}</td><td>{date(row.validFrom)}</td></tr>)}
          {!costs.length && <tr><td colSpan={5}>{search ? 'По запросу ничего не найдено.' : 'Себестоимость ещё не загружена.'}</td></tr>}</tbody>
      </table></div>}
      {tab === 'stocks' && <div className="table-scroll"><table className="product-table">
        <thead><tr><th>Склад</th><th>Артикул</th><th>Товар</th><th>Ед. изм.</th><th>Остаток</th><th>Резерв</th><th>Свободно</th></tr></thead>
        <tbody>{stocks.map(row => <tr key={row.warehouse + '|' + row.sku}><td>{row.warehouse}</td><td>{row.sku}</td><td>{row.name}</td><td>{row.unit}</td>
          <td>{formatPlanQuantity(row.quantity)}</td><td>{formatPlanQuantity(row.reservedQuantity)}</td><td>{formatPlanQuantity(row.availableQuantity)}</td></tr>)}
          {!stocks.length && <tr><td colSpan={7}>{search ? 'По запросу ничего не найдено.' : 'Складские остатки ещё не загружены.'}</td></tr>}</tbody>
      </table></div>}
      {tab === 'history' && <div className="table-scroll"><table className="product-table">
        <thead><tr><th>Дата загрузки</th><th>Раздел</th><th>Файл</th><th>Строк</th><th>Дата среза</th><th>Администратор</th></tr></thead>
        <tbody>{resource.data?.history.map(row => <tr key={row.id}><td>{timestamp.format(new Date(row.importedAt))}</td>
          <td>{row.kind === 'COSTS' ? 'Себестоимость' : 'Остатки'}</td><td>{row.filename}</td><td>{row.rowCount}</td>
          <td>{row.snapshotDate ? date(row.snapshotDate) : '—'}</td><td>{row.importedBy}</td></tr>)}
          {!resource.data?.history.length && <tr><td colSpan={6}>Файлы ещё не загружались.</td></tr>}</tbody>
      </table></div>}
    </section>}
    {importing && <XlsxImportDialog<ImportResult> options={{
      endpoint: '/internal-data/' + importing + '/import',
      title: importing === 'costs' ? 'Импорт себестоимости' : 'Импорт складских остатков',
      submit: 'Проверить и загрузить', failure: 'Не удалось загрузить внутренние данные.',
      hint: importing === 'costs'
        ? 'Лист «Себестоимость»: артикул, себестоимость единицы, дата начала действия. Все поля обязательны. Себестоимость и лимит затрат — без НДС.'
        : 'Лист «Остатки»: дата среза, склад, артикул, остаток и резерв. Одна дата на весь файл. Срез за эту дату будет полностью заменён; отсутствующие строки не сохранятся.',
    }} onClose={() => setImporting(null)} onImported={imported}/>}
  </>
}
