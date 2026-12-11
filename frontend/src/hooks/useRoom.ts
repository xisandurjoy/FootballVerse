import { Client } from '@stomp/stompjs'
import { useCallback, useEffect, useRef, useState } from 'react'
import { api, ApiError, errorText } from '../api'
import type { Room } from '../types'

export function useRoom(code: string, token: string) {
  const [room, setRoom] = useState<Room>()
  const [connected, setConnected] = useState(false)
  const [error, setError] = useState('')
  const [loadError, setLoadError] = useState('')
  const [accessLost, setAccessLost] = useState(false)
  const [busy, setBusy] = useState(false)
  const [serverOffset, setServerOffset] = useState(0)
  const acting = useRef(false)
  const request = useRef(0)
  const generation = useRef(0)
  const latestView = useRef<Room | undefined>(undefined)
  const lastResponse = useRef(0)
  const flushUpdates = useRef<() => void>(() => {})

  const acceptView = useCallback((view: Room, started: number) => {
    const previous = latestView.current
    if (previous && (view.revision < previous.revision ||
      (view.revision === previous.revision && view.serverTime < previous.serverTime))) return
    latestView.current = view
    lastResponse.current = Date.now()
    setRoom(view)
    setServerOffset(view.serverTime - (started + Date.now()) / 2)
    setLoadError('')
  }, [])

  const refresh = useCallback(async () => {
    const serial = ++request.current
    const lifecycle = generation.current
    const started = Date.now()
    try {
      const view = await api<Room>('/' + code, { token })
      if (serial !== request.current || lifecycle !== generation.current) return
      acceptView(view, started)
    } catch (reason) {
      if (serial !== request.current || lifecycle !== generation.current) return
      if (reason instanceof ApiError && [403, 404].includes(reason.status)) setAccessLost(true)
      setLoadError(errorText(reason))
    }
  }, [code, token, acceptView])

  useEffect(() => {
    if (accessLost) return
    generation.current++
    void refresh()
    let closed = false
    let socketReady = false
    let queued: number | undefined
    let newestRevision = -1
    let presenceChanged = false
    let expiredDeadline: number | undefined
    function scheduleRefresh() {
      if (closed || acting.current || queued !== undefined) return
      queued = window.setTimeout(() => {
        queued = undefined
        if (acting.current) return
        const current = latestView.current
        const expired = current?.dice?.deadline === expiredDeadline && expiredDeadline !== undefined && !current?.dice?.locked
        const needsRefresh = presenceChanged || expired || newestRevision > (current?.revision ?? -1)
        presenceChanged = false
        expiredDeadline = undefined
        newestRevision = -1
        if (needsRefresh) void refresh()
      }, 30)
    }
    flushUpdates.current = scheduleRefresh
    const client = new Client({
      brokerURL: (location.protocol === 'https:' ? 'wss:' : 'ws:') + '//' + location.host + '/ws',
      reconnectDelay: 1800,
      heartbeatIncoming: 10000,
      heartbeatOutgoing: 10000,
      connectionTimeout: 6000,
      onConnect: () => {
        if (closed) return
        client.subscribe('/topic/rooms/' + code, ({ body }) => {
          if (/^r\d+$/.test(body)) {
            const revision = Number(body.slice(1))
            if (revision <= (latestView.current?.revision ?? -1)) return
            newestRevision = Math.max(newestRevision, revision)
          } else if (/^d\d+$/.test(body)) {
            const deadline = Number(body.slice(1))
            const view = latestView.current
            if (deadline !== view?.dice?.deadline || view.you !== view.dice.activeId) return
            expiredDeadline = deadline
          } else presenceChanged = true
          scheduleRefresh()
        }, { Authorization: 'Bearer ' + token })
        socketReady = true
        setConnected(true)
        void refresh()
      },
      onWebSocketClose: () => { socketReady = false; if (!closed) setConnected(false) },
      onStompError: () => { socketReady = false; if (!closed) setConnected(false) },
    })
    function pause() {
      request.current++
      socketReady = false
      setConnected(false)
      void client.deactivate({ force: true })
    }
    function resume() {
      client.activate()
      void refresh()
    }
    function restore(event: PageTransitionEvent) {
      if (event.persisted) resume()
    }
    client.activate()
    window.addEventListener('pagehide', pause)
    window.addEventListener('pageshow', restore)
    window.addEventListener('offline', pause)
    window.addEventListener('online', resume)
    const interval = window.setInterval(() => {
      if (navigator.onLine && !acting.current && (!socketReady || Date.now() - lastResponse.current >= 15000)) {
        void refresh()
      }
    }, 5000)
    return () => {
      closed = true
      generation.current++
      window.clearInterval(interval)
      window.clearTimeout(queued)
      flushUpdates.current = () => {}
      window.removeEventListener('pagehide', pause)
      window.removeEventListener('pageshow', restore)
      window.removeEventListener('offline', pause)
      window.removeEventListener('online', resume)
      void client.deactivate({ force: true })
    }
  }, [code, token, refresh, accessLost])

  const act = useCallback(async (path: string, body: Record<string, unknown> = {}, method = 'POST') => {
    if (!room || acting.current) return false
    acting.current = true
    setBusy(true)
    setError('')
    const lifecycle = generation.current
    const started = Date.now()
    const snapshot = path === 'dice' || path === 'pick'
    try {
      const view = await api<Room | undefined>('/' + code + '/' + path + (snapshot ? '?snapshot=true' : ''), {
        token, method, body: { ...body, revision: room.revision },
      })
      if (lifecycle !== generation.current) return false
      if (view) acceptView(view, started)
      else await refresh()
      return true
    } catch (reason) {
      setError(errorText(reason))
      await refresh()
      return false
    } finally {
      setBusy(false)
      acting.current = false
      flushUpdates.current()
    }
  }, [room, code, token, refresh, acceptView])

  return { room, connected, error: loadError || error, accessLost, busy, serverOffset, refresh, act }
}

export type RoomAction = ReturnType<typeof useRoom>['act']
