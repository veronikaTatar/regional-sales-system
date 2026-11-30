import { render, screen, fireEvent, waitFor } from '@testing-library/react'
import { afterEach, expect, it, vi } from 'vitest'
import { PlanPrintButton } from './PlanPrintButton'
import { apiBlob } from '../../api/client'
vi.mock('../../api/client',()=>({apiBlob:vi.fn()}))
afterEach(()=>{vi.restoreAllMocks();vi.unstubAllGlobals()})
it('downloads the approved plan as a PDF',async()=>{
  vi.mocked(apiBlob).mockResolvedValue(new Blob(['%PDF-test'],{type:'application/pdf'}))
  const create=vi.fn(()=> 'blob:plan')
  vi.stubGlobal('URL',Object.assign(URL,{createObjectURL:create,revokeObjectURL:vi.fn()}))
  const click=vi.spyOn(HTMLAnchorElement.prototype,'click').mockImplementation(function(this:HTMLAnchorElement){expect(this.download).toBe('regional-plan-7.pdf')})
  render(<PlanPrintButton planId={7}/>)
  fireEvent.click(screen.getByRole('button',{name:'Печатать'}))
  await waitFor(()=>expect(click).toHaveBeenCalledOnce())
  expect(apiBlob).toHaveBeenCalledWith('/plans/7/pdf')
})
it('shows errors and enables retry after failure',async()=>{
  vi.mocked(apiBlob).mockRejectedValue(new Error('Печать доступна только для утверждённого плана'))
  render(<PlanPrintButton planId={7}/>)
  fireEvent.click(screen.getByRole('button',{name:'Печатать'}))
  expect(await screen.findByRole('alert')).toHaveTextContent('Печать доступна только для утверждённого плана')
  expect(screen.getByRole('button',{name:'Печатать'})).toBeEnabled()
})
