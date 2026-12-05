import { AbcAnalysis } from '../features/analytics/AbcAnalysis'
import { Navigate, useSearchParams } from 'react-router-dom'
import { WorkspaceTabs } from '../components/WorkspaceTabs'
import { ShipmentAnalysis } from '../features/analytics/ShipmentAnalysis'
import { AnalyticsPage } from './AnalyticsPage'
import { RegionsPage } from './CatalogPages'
import { PlansPage } from './PlansPage'
import { ProductsPage } from './ProductsPage'
import { ReportsPage } from './ReportsPage'
import { PageHeading } from './WorkspacePages'

export function AnalystTasksPage() {
  const [params] = useSearchParams()
  const requested = params.get('tab')
  const tab = requested === 'recommendations' || requested === 'plan-fact' ? requested : 'pending'
  return <>
    <PageHeading title="Задания на анализ" subtitle="Региональные планы, переданные рекомендации и выполнение планов."/>
    <WorkspaceTabs label="Задания на анализ" active={tab} items={[
      { id: 'pending', title: 'К анализу', to: '/purchasing-power' },
      { id: 'recommendations', title: 'Переданные рекомендации', to: '/purchasing-power?tab=recommendations' },
      { id: 'plan-fact', title: 'План и факт', to: '/purchasing-power?tab=plan-fact' },
    ]}/>
    {tab === 'pending' && <PlansPage mode="analysis" embedded/>}
    {tab === 'recommendations' && <AnalyticsPage history embedded/>}
    {tab === 'plan-fact' && <ReportsPage embedded/>}
  </>
}

export function SalesAnalysisPage({ head = false }: { head?: boolean } = {}) {
  const [params] = useSearchParams()
  const legacyPlan = params.get('plan')
  if (!head && params.get('tab') !== 'purchasing-power' && legacyPlan && /^\d+$/.test(legacyPlan)) return <Navigate to={'/plans/' + legacyPlan + '?tab=analysis'} replace/>
  if (params.get('tab') === 'plan-fact') return <Navigate to="/purchasing-power?tab=plan-fact" replace/>
  const tab = params.get('tab') === 'abc' ? 'abc' : head || params.get('tab') === 'purchasing-power' ? 'purchasing-power' : 'shipments'
  return <>
    <PageHeading title="Аналитика сбыта" subtitle="Динамика отгрузок и результаты расчётов покупательной способности регионов."/>
    <WorkspaceTabs label="Аналитика сбыта" active={tab} items={[
      ...(!head ? [{ id: 'shipments', title: 'Отгрузки', to: '/analytics' }] : []),
      { id: 'abc', title: 'ABC-анализ ассортимента', to: '/analytics?tab=abc' },
      { id: 'purchasing-power', title: 'Покупательная способность', to: '/analytics?tab=purchasing-power' },
    ]}/>
    {tab === 'abc' ? <AbcAnalysis/> : tab === 'purchasing-power' ? <AnalyticsPage embedded/> : <ShipmentAnalysis/>}
  </>
}

export function AnalystDirectoriesPage() {
  const [params] = useSearchParams()
  const regions = params.get('tab') === 'regions'
  return <>
    <PageHeading title="Справочники" subtitle="Каталог товаров и география сбыта."/>
    <WorkspaceTabs label="Справочники" active={regions ? 'regions' : 'products'} items={[
      { id: 'products', title: 'Продукция', to: '/directories' },
      { id: 'regions', title: 'Регионы', to: '/directories?tab=regions' },
    ]}/>
    {regions ? <RegionsPage embedded/> : <ProductsPage embedded/>}
  </>
}
