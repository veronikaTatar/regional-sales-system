import { render, screen } from '@testing-library/react'
import { MemoryRouter } from 'react-router-dom'
import { expect, it, vi } from 'vitest'
import { App } from '../App'
import { useAuth } from '../features/auth/AuthContext'
import { navigationFor } from '../components/navigation'
import type { Role } from '../types'
vi.mock('../features/auth/AuthContext', () => ({ useAuth: vi.fn() }))
vi.mock('../hooks/useResource', () => ({ useResource: () => ({ data: [], loading: false, error: '', refresh: vi.fn() }) }))
vi.mock('./ProductsPage', () => ({ ProductsPage: () => <h1>Каталог продукции</h1> }))
function open(path: string, role: Role) {
 vi.mocked(useAuth).mockReturnValue({ user: { id: 1, login: 'employee', fullName: 'Иван Иванов', role, roleName: role }, loading: false, logout: vi.fn() } as unknown as ReturnType<typeof useAuth>)
 render(<MemoryRouter initialEntries={[path]}><App/></MemoryRouter>)
}
it.each<Role>(['ADMIN','MANAGER','ANALYST','SALES_HEAD'])('removes region pages from navigation and dashboard for %s', async role => {
 expect(navigationFor(role).some(page => page.path === '/regions')).toBe(false)
 open('/regions', role)
 expect(await screen.findByRole('heading', { name: /Здравствуйте/ })).toBeVisible()
 expect(screen.queryByRole('link', { name: 'Регионы' })).toBeNull()
 expect(screen.queryByText('Доступные регионы')).toBeNull()
})
it('redirects an old region detail URL to the dashboard', async () => {
 open('/regions/2', 'MANAGER')
 expect(await screen.findByRole('heading', { name: /Здравствуйте/ })).toBeVisible()
})
it('redirects the former analyst region tab to the product catalog', async () => {
 open('/directories?tab=regions', 'ANALYST')
 expect(await screen.findByRole('heading', { name: 'Каталог продукции' })).toBeVisible()
 expect(screen.queryByRole('link', { name: 'Регионы' })).toBeNull()
})
