interface Csrf { token: string; headerName: string }
let csrf: Csrf | null = null
let accessToken: string | null = null
let refreshFlight: Promise<void> | null = null
let generation = 0
export function setAccessToken(token: string | null | undefined) { accessToken = token ?? null; generation++ }
export function clearAuthMemory() { setAccessToken(null); resetCsrf() }
export function resetCsrf() { csrf = null }
export class ApiError extends Error {
  status: number
  code: string
  fieldErrors: Record<string, string>
  replacementToken?: string
  constructor(status: number, message: string, code = 'REQUEST_FAILED', fieldErrors: Record<string, string> = {},
    replacementToken?: string) {
    super(message)
    this.status = status
    this.code = code
    this.fieldErrors = fieldErrors
    this.replacementToken = replacementToken
  }
}
async function checked(response: Response): Promise<Response> {
  if (!response.ok) {
    const data = await response.json().catch(() => ({}))
    throw new ApiError(response.status, data.message ?? 'Не удалось выполнить запрос. Попробуйте ещё раз.',
      data.code, data.fieldErrors ?? {}, typeof data.replacementToken === 'string' ? data.replacementToken : undefined)
  }
  return response
}
async function getCsrf(): Promise<Csrf> {
  if (!csrf) {
    const response = await checked(await fetch('/api/auth/csrf', { credentials: 'include' }))
    csrf = await response.json() as Csrf
  }
  return csrf
}
const publicAuth = (path: string) => /^\/auth\/(login|register|refresh|logout|csrf|providers)$/.test(path)
async function refreshAccess() {
  if (!refreshFlight) {
    const currentGeneration = generation
    const refresh = async () => {
      const response = await send('/auth/refresh', { method: 'POST' }, false)
      const data = await checked(response).then(r => r.json()) as { accessToken: string }
      if (generation === currentGeneration) accessToken = data.accessToken
    }
    const locks = typeof navigator !== 'undefined' ? navigator.locks : undefined
    refreshFlight = (async () => { if (locks) await locks.request('regsales-refresh', refresh); else await refresh() })().finally(() => { refreshFlight = null })
  }
  return refreshFlight
}
async function send(path: string, options: RequestInit, authenticated: boolean): Promise<Response> {
  const headers = new Headers(options.headers)
  if (typeof options.body === 'string' && !headers.has('Content-Type')) headers.set('Content-Type', 'application/json')
  if (authenticated && accessToken) headers.set('Authorization', 'Bearer ' + accessToken)
  const mutation = options.method && !['GET', 'HEAD', 'OPTIONS'].includes(options.method.toUpperCase())
  if (mutation) { const token = await getCsrf(); headers.set(token.headerName, token.token) }
  const execute = () => fetch(`/api${path}`, { ...options, headers, credentials: 'include' })
  let response = await execute()
  if (mutation && response.status === 403) {
    const data = await response.clone().json().catch(() => ({}))
    if (data.code === 'CSRF_INVALID') {
      resetCsrf(); const fresh = await getCsrf(); headers.set(fresh.headerName, fresh.token)
      response = await execute()
    }
  }
  return response
}
async function request<T>(path: string, options: RequestInit, read: (response: Response) => T | Promise<T>): Promise<T> {
  try {
    let response = await send(path, options, !publicAuth(path))
    if (response.status === 401 && !publicAuth(path)) {
      try {
        await refreshAccess()
        response = await send(path, options, true)
      } catch (error) {
        if (error instanceof ApiError && error.status === 401) { clearAuthMemory(); window.dispatchEvent(new Event('session-expired')) }
        throw error
      }
    }
    if (response.status === 401 && !publicAuth(path)) { clearAuthMemory(); window.dispatchEvent(new Event('session-expired')) }
    return read(await checked(response))
  } catch (error) {
    if (error instanceof ApiError) throw error
    throw new ApiError(0, 'Сервер недоступен. Проверьте подключение и повторите попытку.', 'NETWORK_ERROR')
  }
}

export function api<T>(path: string, options: RequestInit = {}): Promise<T> {
  return request(path, options, response => response.status === 204 ? undefined as T : response.json() as Promise<T>)
}

export function apiBlob(path: string): Promise<Blob> {
  return request(path, {}, response => response.blob())
}
