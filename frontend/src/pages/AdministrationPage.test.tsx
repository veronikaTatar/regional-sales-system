import { render, screen, within } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { MemoryRouter } from 'react-router-dom'
import { expect, it, vi } from 'vitest'
import { AdministrationPage } from './AdministrationPage'
import type { ManagedUser } from '../features/administration/types'

const { resource } = vi.hoisted(() => ({ resource: vi.fn() }))
vi.mock('../hooks/useResource', () => ({ useResource: resource }))
vi.mock('../features/auth/AuthContext', () => ({ useAuth: () => ({ user: { id: 100 }, updateCurrentUser: vi.fn(), refresh: vi.fn() }) }))

function openAccounts() {
  const accounts: ManagedUser[] = Array.from({ length: 23 }, (_, index) => ({
    id: index + 1, login: `employee${index + 1}`, fullName: `Сотрудник ${index + 1}`, email: null,
    role: index < 12 ? 'MANAGER' : 'ANALYST', roleName: index < 12 ? 'Менеджер' : 'Аналитик', active: index < 21,
  }))
  resource.mockImplementation((path: string) => ({ data: path === '/users' ? accounts : [
    { code: 'MANAGER', name: 'Менеджер' }, { code: 'ANALYST', name: 'Аналитик' },
  ], loading: false, error: '', refresh: vi.fn() }))
  const view = render(<MemoryRouter><AdministrationPage/></MemoryRouter>)
  return { accounts, ...view }
}

function rows() { return within(screen.getByRole('table')).getAllByRole('row').slice(1) }

it('shows ten accounts per page and handles the last page', async () => {
  const user = userEvent.setup()
  openAccounts()
  expect(rows()).toHaveLength(10)
  expect(screen.getByText('Показано 1–10 из 23')).toBeVisible()
  expect(screen.getByRole('button', { name: 'Предыдущая страница' })).toBeDisabled()
  await user.click(screen.getByRole('button', { name: 'Следующая страница' }))
  expect(rows()).toHaveLength(10)
  expect(within(rows()[0]).getByText('employee11')).toBeVisible()
  await user.click(screen.getByRole('button', { name: 'Следующая страница' }))
  expect(rows()).toHaveLength(3)
  expect(screen.getByText('Показано 21–23 из 23')).toBeVisible()
  expect(screen.getByRole('button', { name: 'Следующая страница' })).toBeDisabled()
})

it('filters the whole list and resets the page for search, role and status', async () => {
  const user = userEvent.setup()
  openAccounts()
  const next = () => screen.getByRole('button', { name: 'Следующая страница' })
  await user.click(next())
  await user.type(screen.getByRole('searchbox'), 'employee23')
  expect(rows()).toHaveLength(1)
  expect(screen.getByText('Показано 1–1 из 1')).toBeVisible()
  await user.clear(screen.getByRole('searchbox'))
  await user.click(next())
  await user.selectOptions(screen.getByLabelText('Фильтр по роли'), 'MANAGER')
  expect(screen.getByText('Показано 1–10 из 12')).toBeVisible()
  await user.click(next())
  await user.selectOptions(screen.getByLabelText('Фильтр по роли'), '')
  await user.click(next())
  await user.selectOptions(screen.getByLabelText('Фильтр по статусу'), 'blocked')
  expect(rows()).toHaveLength(2)
  expect(screen.getByText('Показано 1–2 из 2')).toBeVisible()
  await user.type(screen.getByRole('searchbox'), 'нет совпадений')
  expect(screen.queryByRole('navigation', { name: 'Страницы пользователей' })).toBeNull()
  await user.click(screen.getByRole('button', { name: 'Сбросить фильтры' }))
  expect(screen.getByText('Показано 1–10 из 23')).toBeVisible()
})

it('returns to the last available page when a refreshed list shrinks', async () => {
  const user = userEvent.setup()
  const { accounts, rerender } = openAccounts()
  await user.click(screen.getByRole('button', { name: 'Следующая страница' }))
  await user.click(screen.getByRole('button', { name: 'Следующая страница' }))
  accounts.splice(10)
  rerender(<MemoryRouter><AdministrationPage/></MemoryRouter>)
  expect(screen.getByText('Показано 1–10 из 10')).toBeVisible()
  expect(rows()).toHaveLength(10)
})
