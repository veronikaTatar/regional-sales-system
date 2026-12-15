import { useState } from 'react'
import type { ComponentPropsWithoutRef, SubmitEvent } from 'react'

export type FormControl = HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement
interface Issue { control: FormControl; label: string; message: string }

function fieldLabel(control: FormControl) {
  const label = control.labels?.[0]?.cloneNode(true) as HTMLElement | undefined
  label?.querySelectorAll('input, select, textarea, small, button').forEach(node => node.remove())
  return control.getAttribute('aria-label') || label?.textContent?.trim().replace(/\s+/g, ' ') || control.name || 'Поле'
}

export function fieldError(control: FormControl): string | null {
  if (!control.willValidate || control.matches(':disabled')) return null
  const value = control.value
  const input = control instanceof HTMLInputElement ? control : null
  if (control.validity.badInput) return 'Введите корректное значение'
  const empty = input?.type === 'file' ? !input.files?.length : !value.trim()
  if ((input?.type !== 'file' && control.validity.valueMissing) || (control.required && empty)) {
    return control.dataset.requiredError || (input?.type === 'file' ? 'Выберите файл' : 'Заполните поле')
  }
  if (input?.type === 'file') {
    const files = Array.from(input.files ?? [])
    if (input.accept.includes('.xlsx') && files.some(file => !file.name.toLowerCase().endsWith('.xlsx'))) return 'Выберите файл в формате XLSX'
    if (files.some(file => file.size === 0)) return 'Файл пуст'
    if (files.some(file => file.size > 1024 * 1024)) return 'Размер файла должен быть не более 1 МБ'
    return null
  }
  if (!value) return null
  // Проверяем длину явно: нативная validity не всегда учитывает значения,
  // заданные программно, например при заполнении формы из сохранённых данных.
  if (control instanceof HTMLInputElement || control instanceof HTMLTextAreaElement) {
    if (control.minLength > 0 && value.length < control.minLength) return `Введите не менее ${control.minLength} символов`
    if (control.maxLength >= 0 && value.length > control.maxLength) return `Допустимо не более ${control.maxLength} символов`
  }
  if (input?.type === 'email' && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value)) return 'Введите корректный email, например name@example.by'
  if (input?.type === 'password' && input.minLength >= 8 && new TextEncoder().encode(value).length > 72) return 'Пароль должен занимать не более 72 байт UTF-8'
  if (input?.type === 'date') {
    if (!/^\d{4}-\d{2}-\d{2}$/.test(value) || value < '1000-01-01' || value > '9999-12-31') return 'Укажите дату с годом от 1000 до 9999'
    if (input.min && value < input.min) return 'Дата должна быть не раньше ' + input.min.split('-').reverse().join('.')
    if (input.max && value > input.max) return input.name === 'shipmentDate' ? 'Дата отгрузки не может быть позже сегодняшней' : 'Дата должна быть не позже ' + input.max.split('-').reverse().join('.')
  }
  if (input?.dataset.belstatUrl && value) {
    try {
      const url = new URL(value)
      if (url.protocol !== 'https:' || !['belstat.gov.by', 'www.belstat.gov.by'].includes(url.hostname) || url.username || url.password || (url.port && url.port !== '443')) return 'Укажите HTTPS-ссылку на официальный сайт Белстата'
    } catch { return 'Укажите корректную HTTPS-ссылку Белстата' }
  }
  if (control.validity.typeMismatch) return input?.type === 'url' ? 'Введите полный адрес, например https://example.by' : 'Проверьте формат значения'
  if (control.validity.patternMismatch) return control.title || 'Проверьте формат значения'
  if (control.validity.rangeUnderflow) return `Значение должно быть не меньше ${input?.min}`
  if (control.validity.rangeOverflow) return `Значение должно быть не больше ${input?.max}`
  if (control.validity.stepMismatch) return `Укажите значение с шагом ${input?.step || '1'}`
  if (control.validity.customError) return control.validationMessage
  return null
}

export function ValidatedForm({ children, onSubmit, ...props }: ComponentPropsWithoutRef<'form'>) {
  const [issues, setIssues] = useState<Issue[]>([])
  function focus(control: FormControl) {
    let parent = control.parentElement
    while (parent) { if (parent instanceof HTMLDetailsElement) parent.open = true; parent = parent.parentElement }
    control.focus()
  }
  function submit(event: SubmitEvent<HTMLFormElement>) {
    const errors: Issue[] = []
    for (const control of Array.from(event.currentTarget.elements)) {
      if (!(control instanceof HTMLInputElement || control instanceof HTMLSelectElement || control instanceof HTMLTextAreaElement)) continue
      const message = fieldError(control)
      if (message) errors.push({ control, label: fieldLabel(control), message })
    }
    for (const [startName, endName] of [['from', 'to'], ['startDate', 'endDate']]) {
      const start = event.currentTarget.elements.namedItem(startName)
      const end = event.currentTarget.elements.namedItem(endName)
      if (start instanceof HTMLInputElement && end instanceof HTMLInputElement && start.type === 'date' && end.type === 'date'
        && start.value && end.value && end.value < start.value && !errors.some(issue => issue.control === end)) {
        errors.push({ control: end, label: fieldLabel(end), message: 'Дата окончания должна быть не раньше даты начала' })
      }
    }
    setIssues(errors)
    if (errors.length) { event.preventDefault(); focus(errors[0].control); return }
    // После базовых проверок форма выполняет свои предметные проверки и запрос.
    onSubmit?.(event)
  }
  return <form {...props} noValidate onSubmit={submit} onInputCapture={() => { if (issues.length) setIssues([]) }} onChangeCapture={() => { if (issues.length) setIssues([]) }}>
    {issues.length > 0 && <div className="alert alert-error form-validation-summary" role="alert">
      <strong>Проверьте заполнение полей:</strong>
      <ul>{issues.map((issue, index) => <li key={index}><button type="button" className="text-button" onClick={() => focus(issue.control)}>
        <strong>{issue.label}</strong>: <span>{issue.message}</span>
      </button></li>)}</ul>
    </div>}
    {children}
  </form>
}
