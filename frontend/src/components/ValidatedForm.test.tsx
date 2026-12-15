import { fireEvent, render, screen } from '@testing-library/react'
import { expect, it, vi } from 'vitest'
import { ValidatedForm } from './ValidatedForm'

it('blocks blank text and malformed email, focuses the first error, then permits correction', () => {
  const saved = vi.fn(event => event.preventDefault())
  const { container } = render(<ValidatedForm onSubmit={saved}>
    <label>Название<input name="name" required defaultValue="   "/></label>
    <label>Email<input name="email" type="email" required defaultValue="4"/></label>
    <button>Сохранить</button>
  </ValidatedForm>)
  fireEvent.submit(container.querySelector('form')!)
  expect(screen.getByText('Заполните поле')).toBeInTheDocument()
  expect(screen.getByText(/Введите корректный email/)).toBeInTheDocument()
  expect(screen.getByLabelText('Название')).toHaveFocus()
  expect(saved).not.toHaveBeenCalled()
  fireEvent.change(screen.getByLabelText('Название'), { target: { value: 'Розетка' } })
  fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'name@example.by' } })
  fireEvent.submit(container.querySelector('form')!)
  expect(saved).toHaveBeenCalledOnce()
})
it('checks the order of dates even without browser calendar validation', () => {
  const saved = vi.fn()
  const { container } = render(<ValidatedForm onSubmit={saved}>
    <label>Начало<input type="date" name="startDate" defaultValue="2026-05-02"/></label>
    <label>Окончание<input type="date" name="endDate" defaultValue="2026-05-01"/></label>
  </ValidatedForm>)
  fireEvent.submit(container.querySelector('form')!)
  expect(screen.getByText('Дата окончания должна быть не раньше даты начала')).toBeInTheDocument()
  expect(saved).not.toHaveBeenCalled()
})
it.each(['extension', 'empty', 'size'] as const)('rejects an invalid upload: %s', kind => {
  const [file, message]: [File, string] = kind === 'extension'
    ? [new File(['data'], 'wrong.csv'), 'Выберите файл в формате XLSX']
    : kind === 'empty' ? [new File([], 'empty.xlsx'), 'Файл пуст']
      : [new File([new Uint8Array(1024 * 1024 + 1)], 'large.xlsx'), 'Размер файла должен быть не более 1 МБ']
  const saved = vi.fn()
  const { container } = render(<ValidatedForm onSubmit={saved}><label>Файл<input type="file" accept=".xlsx" required/></label></ValidatedForm>)
  fireEvent.change(screen.getByLabelText('Файл'), { target: { files: [file] } })
  fireEvent.submit(container.querySelector('form')!)
  expect(screen.getByText(message)).toBeInTheDocument()
  expect(saved).not.toHaveBeenCalled()
})
it('permits a nonempty XLSX upload', () => {
  const saved = vi.fn(event => event.preventDefault())
  const { container } = render(<ValidatedForm onSubmit={saved}><label>Файл<input type="file" accept=".xlsx" required/></label></ValidatedForm>)
  fireEvent.change(screen.getByLabelText('Файл'), { target: { files: [new File(['data'], 'valid.xlsx')] } })
  fireEvent.submit(container.querySelector('form')!)
  expect(saved).toHaveBeenCalledOnce()
})
