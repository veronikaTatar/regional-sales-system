import { render, screen, within } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { expect, it, vi } from 'vitest'
import { PlansPage } from './PlansPage'
import { useAuth } from '../features/auth/AuthContext'
vi.mock('../features/auth/AuthContext',()=>({useAuth:vi.fn(()=>({user:{role:'SALES_HEAD'}}))}))
vi.mock('../hooks/useResource',()=>({useResource:()=>({data:[
  {id:1,regionName:'Минск',periodStart:'2026-11-01',periodEnd:'2026-11-30',status:'APPROVED',plannedRevenue:'5000.00',targetRevenue:'5000.00'},
  {id:2,regionName:'Брестская область',periodStart:'2026-11-01',periodEnd:'2026-11-30',status:'IN_PROGRESS',plannedRevenue:'5000.00',targetRevenue:'5000.00'},
],loading:false,error:null})}))
it('offers printing only for approved plans and only to the head',()=>{
  const {rerender}=render(<MemoryRouter><PlansPage/></MemoryRouter>)
  const rows=screen.getAllByRole('row')
  expect(within(rows[1]).getByRole('button',{name:'Печатать'})).toBeInTheDocument()
  expect(within(rows[2]).queryByRole('button',{name:'Печатать'})).not.toBeInTheDocument()
  vi.mocked(useAuth).mockReturnValue({user:{role:'MANAGER'}} as ReturnType<typeof useAuth>)
  rerender(<MemoryRouter><PlansPage/></MemoryRouter>)
  expect(screen.queryByRole('button',{name:'Печатать'})).not.toBeInTheDocument()
})
