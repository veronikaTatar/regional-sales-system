import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { render, screen, waitFor } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { AuthProvider } from './AuthContext'
import { ChangePasswordForm } from './ChangePasswordForm'
import { resetCsrf } from '../../api/client'
import type { Role, User } from '../../types'

const response = (body: unknown, status = 200) => new Response(JSON.stringify(body), {
  status, headers: { 'Content-Type': 'application/json' },
})
function setup(role: Role = 'MANAGER', hasPassword = true, fail = false) {
  const account: User = { id: 1, login: 'employee', email: 'employee@example.by', fullName: 'Иван Иванов', role, roleName: role, hasPassword }
  const changes: { body: unknown; csrf: string | null }[] = []
  vi.stubGlobal('fetch', vi.fn(async (input: RequestInfo | URL, options?: RequestInit) => {
    if (String(input) === '/api/auth/me') return response(account)
    if (String(input) === '/api/auth/csrf') return response({ token: 'csrf-token', headerName: 'X-CSRF-TOKEN' })
    if (String(input) === '/api/auth/password') {
      changes.push({ body: JSON.parse(String(options?.body)), csrf: new Headers(options?.headers).get('X-CSRF-TOKEN') })
      return fail ? response({ message: 'Проверьте заполнение формы', fieldErrors: { currentPassword: 'Текущий пароль указан неверно' } }, 400)
        : response({ ...account, hasPassword: true, accessToken: "renewed-access" })
    }
    throw new Error(`Unexpected request: ${String(input)}`)
  }))
  render(<AuthProvider><ChangePasswordForm/></AuthProvider>)
  return changes
}
beforeEach(resetCsrf)
afterEach(() => vi.unstubAllGlobals())

it.each<Role>(['ADMIN', 'MANAGER', 'ANALYST', 'SALES_HEAD'])('changes password for %s and clears sensitive fields', async role => {
  const changes = setup(role)
  const user = userEvent.setup()
  await user.type(await screen.findByLabelText('Текущий пароль'), 'Previous123!')
  await user.type(screen.getByLabelText('Новый пароль'), 'Updated456!')
  await user.type(screen.getByLabelText('Повторите новый пароль'), 'Updated456!')
  await user.click(screen.getByRole('button', { name: 'Сохранить пароль' }))
  expect(await screen.findByRole('status')).toHaveTextContent('Пароль сохранён')
  expect(changes).toEqual([{ body: { currentPassword: 'Previous123!', newPassword: 'Updated456!', confirmPassword: 'Updated456!' }, csrf: 'csrf-token' }])
  expect(screen.getByLabelText('Текущий пароль')).toHaveValue('')
  expect(screen.getByLabelText('Новый пароль')).toHaveValue('')
  expect(screen.getByLabelText('Повторите новый пароль')).toHaveValue('')
})

it('rejects mismatched confirmation without sending a request', async () => {
  const changes = setup(); const user = userEvent.setup()
  await user.type(await screen.findByLabelText('Текущий пароль'), 'Previous123!')
  await user.type(screen.getByLabelText('Новый пароль'), 'Updated456!')
  await user.type(screen.getByLabelText('Повторите новый пароль'), 'Different789!')
  await user.click(screen.getByRole('button', { name: 'Сохранить пароль' }))
  expect(await screen.findByText('Пароли не совпадают')).toBeInTheDocument()
  expect(changes).toHaveLength(0)
})

it('shows incorrect current password without leaving the profile', async () => {
  setup('ANALYST', true, true); const user = userEvent.setup()
  await user.type(await screen.findByLabelText('Текущий пароль'), 'wrong-password')
  await user.type(screen.getByLabelText('Новый пароль'), 'Updated456!')
  await user.type(screen.getByLabelText('Повторите новый пароль'), 'Updated456!')
  await user.click(screen.getByRole('button', { name: 'Сохранить пароль' }))
  expect(await screen.findByText('Текущий пароль указан неверно')).toBeInTheDocument()
  expect(screen.getByLabelText('Текущий пароль')).toHaveAttribute('aria-invalid', 'true')
  expect(screen.getByRole('button', { name: 'Сохранить пароль' })).toBeEnabled()
})

it('sets a local password for a Google-only account', async () => {
  const changes = setup('MANAGER', false); const user = userEvent.setup()
  await screen.findByRole('heading', { name: 'Установка пароля' })
  expect(screen.queryByLabelText('Текущий пароль')).not.toBeInTheDocument()
  await user.type(screen.getByLabelText('Новый пароль'), 'Updated456!')
  await user.type(screen.getByLabelText('Повторите новый пароль'), 'Updated456!')
  await user.click(screen.getByRole('button', { name: 'Сохранить пароль' }))
  await waitFor(() => expect(screen.getByRole('status')).toHaveTextContent('Пароль сохранён'))
  expect(changes[0].body).toEqual({ currentPassword: null, newPassword: 'Updated456!', confirmPassword: 'Updated456!' })
  expect(screen.getByLabelText('Текущий пароль')).toBeInTheDocument()
})
