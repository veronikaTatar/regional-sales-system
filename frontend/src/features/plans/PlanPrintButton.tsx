import { useState } from 'react'
import { Printer } from 'lucide-react'
import { apiBlob } from '../../api/client'

export function PlanPrintButton({ planId }: { planId: number }) {
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')
  async function print() {
    setBusy(true); setError('')
    try {
      const blob = await apiBlob('/plans/' + planId + '/pdf')
      const url = URL.createObjectURL(blob)
      const link = document.createElement('a')
      link.href = url; link.download = 'regional-plan-' + planId + '.pdf'
      document.body.append(link); link.click(); link.remove()
      window.setTimeout(() => URL.revokeObjectURL(url), 1000)
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : 'Не удалось сформировать PDF. Повторите попытку.')
    } finally { setBusy(false) }
  }
  return <span className="plan-print-action">
    <button type="button" className="text-button plan-print-button" title="Скачать PDF утверждённого плана для печати" disabled={busy} onClick={() => void print()}>
      <Printer size={14} aria-hidden="true"/>{busy ? 'Формируем PDF…' : 'Печатать'}
    </button>
    {error && <small role="alert" className="field-error">{error}</small>}
  </span>
}
