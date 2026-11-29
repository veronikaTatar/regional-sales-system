import { useState } from 'react'
import type { FormEvent } from 'react'
import { api, ApiError, resetCsrf } from '../../api/client'
import type { User } from '../../types'
import { useAuth } from './AuthContext'

export function ChangePasswordForm() {
  const { user, updateCurrentUser } = useAuth()
  const [currentPassword, setCurrentPassword] = useState('')
  const [newPassword, setNewPassword] = useState('')
  const [confirmPassword, setConfirmPassword] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  const [fields, setFields] = useState<Record<string, string>>({})
  const [success, setSuccess] = useState(false)
  if (!user) return null
  const hasPassword = user.hasPassword !== false

  const submit = async (event: FormEvent<HTMLFormElement>) => {
    event.preventDefault()
    if (busy) return
    setError(''); setFields({}); setSuccess(false)
    const errors: Record<string, string> = {}
    if (newPassword !== confirmPassword) errors.confirmPassword = 'Пароли не совпадают'
    if (newPassword.trim().length === 0 || newPassword.length < 8 || new TextEncoder().encode(newPassword).length > 72) {
      errors.newPassword = 'Пароль: от 8 символов и не более 72 байт UTF-8'
    }
    if (Object.keys(errors).length) { setFields(errors); return }
    setBusy(true)
    try {
      const account = await api<User>('/auth/password', {
        method: 'POST', body: JSON.stringify({ currentPassword: hasPassword ? currentPassword : null, newPassword, confirmPassword }),
      })
      resetCsrf()
      updateCurrentUser(account)
      setCurrentPassword(''); setNewPassword(''); setConfirmPassword('')
      setSuccess(true)
    } catch (failure) {
      if (failure instanceof ApiError) setFields(failure.fieldErrors)
      setError(failure instanceof Error ? failure.message : 'Не удалось изменить пароль. Повторите попытку.')
    } finally { setBusy(false) }
  }

  return <section className="panel profile-password" aria-labelledby="password-heading">
    <h2 id="password-heading">{hasPassword ? 'Смена пароля' : 'Установка пароля'}</h2>
    <p className="form-note">{hasPassword
      ? 'Введите текущий пароль и задайте новый. После сохранения остальные сеансы будут завершены, а вы останетесь в системе.'
      : 'Вы вошли через Google. Установите пароль, чтобы также входить по логину. Вход через Google сохранится.'}</p>
    <form onSubmit={submit}>
      <input type="text" name="username" autoComplete="username" value={user.login} readOnly hidden/>
      {hasPassword && <div className="password-field"><label htmlFor="current-password">Текущий пароль</label>
        <input id="current-password" name="currentPassword" type="password" autoComplete="current-password"
          value={currentPassword} onChange={event => setCurrentPassword(event.target.value)} required maxLength={72}
          disabled={busy} aria-invalid={!!fields.currentPassword} aria-describedby={fields.currentPassword ? 'current-password-error' : undefined}/>
        {fields.currentPassword && <small id="current-password-error" className="field-error">{fields.currentPassword}</small>}
      </div>}
      <div className="password-field"><label htmlFor="new-password">Новый пароль</label>
        <input id="new-password" name="newPassword" type="password" autoComplete="new-password"
          value={newPassword} onChange={event => setNewPassword(event.target.value)} required minLength={8} maxLength={72}
          disabled={busy} aria-invalid={!!fields.newPassword} aria-describedby="new-password-hint new-password-error"/>
        <small id="new-password-hint" className="form-note">От 8 символов, не более 72 байт UTF-8.</small>
        <small id="new-password-error" className="field-error">{fields.newPassword}</small>
      </div>
      <div className="password-field"><label htmlFor="confirm-password">Повторите новый пароль</label>
        <input id="confirm-password" name="confirmPassword" type="password" autoComplete="new-password"
          value={confirmPassword} onChange={event => setConfirmPassword(event.target.value)} required maxLength={72}
          disabled={busy} aria-invalid={!!fields.confirmPassword} aria-describedby={fields.confirmPassword ? 'confirm-password-error' : undefined}/>
        {fields.confirmPassword && <small id="confirm-password-error" className="field-error">{fields.confirmPassword}</small>}
      </div>
      {error && <div className="alert alert-error" role="alert">{error}</div>}
      {success && <div className="password-success" role="status">Пароль сохранён. Остальные сеансы завершены.</div>}
      <button className="button button-primary" type="submit" disabled={busy}>{busy ? 'Сохранение…' : 'Сохранить пароль'}</button>
    </form>
  </section>
}
