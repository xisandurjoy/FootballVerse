import type { Guest } from './types'

export class ApiError extends Error {
  constructor(public status: number, message: string) { super(message) }
}
export async function api<T>(path: string, options: { method?: string; token?: string; body?: unknown; signal?: AbortSignal } = {}): Promise<T> {
  const response = await fetch('/api/rooms' + path, {
    method: options.method ?? 'GET',
    headers: {
      ...(options.token ? { Authorization: 'Bearer ' + options.token } : {}),
      ...(options.body !== undefined ? { 'Content-Type': 'application/json' } : {}),
    },
    body: options.body === undefined ? undefined : JSON.stringify(options.body),
    signal: options.signal,
  })
  if (!response.ok) {
    const data = await response.json().catch(() => null)
    throw new ApiError(response.status, data?.message ?? 'The server is unavailable. Try again shortly.')
  }
  return response.status === 204 ? undefined as T : response.json()
}
const guestPrefix = 'footballverse.guest.'
const lastRoomKey = 'footballverse.lastRoom'
const tokenKey = (code: string) => guestPrefix + code
export const getToken = (code: string) => localStorage.getItem(tokenKey(code)) ?? undefined
export function clearRoomSession(code: string, token: string) {
  if (getToken(code) !== token) return
  localStorage.removeItem(tokenKey(code))
  localStorage.removeItem('footballverse.identity.' + code)
  if (localStorage.getItem(lastRoomKey) === code) localStorage.removeItem(lastRoomKey)
}
export function rememberGuest(guest: Guest) {
  localStorage.setItem(tokenKey(guest.code), guest.token)
  localStorage.removeItem('footballverse.identity.' + guest.code)
  localStorage.setItem(lastRoomKey, guest.code)
}
export function savedRoomCodes() {
  const last = localStorage.getItem(lastRoomKey)
  const codes = Object.keys(localStorage)
    .filter(key => key.startsWith(guestPrefix))
    .map(key => key.slice(guestPrefix.length))
    .filter(code => /^[A-Z2-9]{8}$/.test(code) && code !== last)
  return last && /^[A-Z2-9]{8}$/.test(last) ? [last, ...codes] : codes
}
export const errorText = (error: unknown) => error instanceof Error ? error.message : 'Something went wrong.'
