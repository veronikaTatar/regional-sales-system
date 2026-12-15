import { fireEvent, render, screen, waitFor } from '@testing-library/react'
import { beforeEach, expect, it, vi } from 'vitest'
import { api } from '../../api/client'
import { UserEditor } from './UserEditor'

vi.mock('../../api/client', async original => ({ ...await original<typeof import('../../api/client')>(), api: vi.fn() }))
beforeEach(() => {
  vi.clearAllMocks()
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', '') }
  HTMLDialogElement.prototype.close = function () { this.removeAttribute('open') }
})
function editor() {
  const saved = vi.fn()
  const result = render(<UserEditor account={null} roles={[{ code: 'MANAGER', name: 'Менеджер' }]}
    self={false} onClose={vi.fn()} onSaved={saved}/>)
  const change = (name: string, value: string) => fireEvent.change(result.container.querySelector(`[name="${name}"]`)!, { target: { value } })
  const submit = () => fireEvent.submit(result.container.querySelector('form')!)
  return { saved, change, submit }
}
it('shows all invalid account fields from the screenshot without sending a request', () => {
  const { change, submit } = editor()
  for (const [name, value] of Object.entries({ fullName: '44', login: '44', email: '4', password: '1', confirmPassword: '2' })) change(name, value)
  submit()
  expect(screen.getByText(/цифры недопустимы/)).toBeInTheDocument()
  expect(screen.getByText(/Логин: 3–60/)).toBeInTheDocument()
  expect(screen.getByText(/Введите корректный email/)).toBeInTheDocument()
  expect(screen.getByText(/Пароль: от 8/)).toBeInTheDocument()
  expect(screen.getByText('Пароли не совпадают')).toBeInTheDocument()
  expect(api).not.toHaveBeenCalled()
})
it('rejects a multibyte password exceeding the BCrypt byte limit', () => {
  const { change, submit } = editor()
  for (const [name, value] of Object.entries({ fullName: 'Анна Петрова', login: 'anna', email: 'anna@example.by', password: 'я'.repeat(40), confirmPassword: 'я'.repeat(40) })) change(name, value)
  submit()
  expect(screen.getByText(/Пароль: от 8/)).toBeInTheDocument()
  expect(api).not.toHaveBeenCalled()
})
it('accepts a name with initials and a hyphen and submits trimmed data', async () => {
  vi.mocked(api).mockResolvedValue({ id: 1 })
  const { change, submit, saved } = editor()
  for (const [name, value] of Object.entries({ fullName: '  Анна-Мария П.  ', login: 'anna.m', email: 'anna@example.by', password: 'Password123!', confirmPassword: 'Password123!' })) change(name, value)
  submit()
  await waitFor(() => expect(saved).toHaveBeenCalled())
  expect(api).toHaveBeenCalledWith('/users', { method: 'POST', body: JSON.stringify({ fullName: 'Анна-Мария П.', login: 'anna.m', email: 'anna@example.by', role: 'MANAGER', password: 'Password123!' }) })
})
