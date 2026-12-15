export function fullNameError(value: string): string | null {
  const name = value.trim()
  if (name.length < 2 || name.length > 150) return 'ФИО должно содержать от 2 до 150 символов'
  if (!/^(?=(?:.*\p{L}){2})[\p{L}\p{M} .'’ʼ-]+$/u.test(name)) return 'ФИО: используйте буквы, пробелы, дефис или апостроф; цифры недопустимы'
  return null
}

export function passwordError(value: string): string | null {
  return !value.trim() || value.length < 8 || value.length > 72 || new TextEncoder().encode(value).length > 72
    ? 'Пароль: от 8 символов и не более 72 байт UTF-8' : null
}
