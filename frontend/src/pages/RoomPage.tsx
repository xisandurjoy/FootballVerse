import { useEffect, useState } from 'react'
import { Link, useNavigate, useParams } from 'react-router-dom'
import { api, clearRoomSession, errorText, getToken, rememberGuest } from '../api'
import { useRoom } from '../hooks/useRoom'
import { ErrorLine, Header } from '../components/Shell'
import { Lobby } from '../components/Lobby'
import { Draft } from '../components/Draft'
import { Results } from '../components/Results'
import { JoinRoom } from './EnterRoom'
import type { Guest, Options } from '../types'

export function RoomPage() {
  const { code = '' } = useParams()
  const canonical = code.toUpperCase()
  return <RoomEntry key={canonical} code={canonical} />
}

function RoomEntry({ code }: { code: string }) {
  const [token, setToken] = useState(() => getToken(code))
  if (!token) return <JoinRoom initialCode={code} onJoined={guest => {
    if (guest.code !== code) window.location.assign('/room/' + guest.code)
    else setToken(guest.token)
  }} />
  return <ActiveRoom code={code} token={token} />
}

function ActiveRoom({ code, token }: { code: string; token: string }) {
  const navigate = useNavigate()
  const { room, connected, error, accessLost, busy, serverOffset, refresh, act } = useRoom(code, token)
  const [options, setOptions] = useState<Options>()
  const [optionsError, setOptionsError] = useState('')
  const [resultAction, setResultAction] = useState<'leave' | 'rematch'>()
  const [resultError, setResultError] = useState('')
  useEffect(() => {
    const request = new AbortController()
    const load = () => void api<Options>('/options', { signal: request.signal }).then(value => {
      setOptions(value); setOptionsError('')
      window.clearInterval(retry)
    }).catch(reason => { if (!request.signal.aborted) setOptionsError(errorText(reason)) })
    const retry = window.setInterval(load, 5000)
    load()
    return () => { window.clearInterval(retry); request.abort() }
  }, [])
  useEffect(() => { if (accessLost) clearRoomSession(code, token) }, [accessLost, code, token])

  async function actOnResult(action: 'leave' | 'rematch') {
    if (resultAction) return
    setResultAction(action)
    setResultError('')
    try {
      if (action === 'leave') {
        await api<void>('/' + code + '/leave', { method: 'POST', token })
        clearRoomSession(code, token)
        navigate('/', { replace: true })
      } else {
        const next = await api<Guest>('/' + code + '/rematch', { method: 'POST', token })
        rememberGuest(next)
        navigate('/room/' + next.code)
      }
    } catch (reason) {
      setResultError(errorText(reason))
      setResultAction(undefined)
    }
  }

  const me = room?.participants.find(member => member.id === room.you)
  const slots = me?.formation ? options?.formations[me.formation] : undefined
  return <><Header connected={connected && !accessLost} />
    {error && <div className="content-width room-notice"><ErrorLine>{error}</ErrorLine></div>}
    {accessLost ? <main className="content-width entry-page"><h1>Room unavailable</h1><Link className="button button-outline" to="/join">Join a room</Link></main>
      : room?.phase === 'RESULTS' && room.result ? <Results result={room.result} members={room.participants}
          squad={me && slots ? { member: me, slots, portraits: room.yourPortraits } : undefined}
          host={Boolean(me?.host)}
          rematchReady={Boolean(room.rematchCode)} pending={Boolean(resultAction)} error={resultError}
          onLeave={() => void actOnResult('leave')} onRematch={() => void actOnResult('rematch')} />
      : room && options && room.phase === 'LOBBY' ? <Lobby room={room} options={options} act={act} busy={busy} />
      : room && options && room.dice ? <Draft key={room.dice.turn} room={room} options={options} act={act} busy={busy} offset={serverOffset} refresh={refresh} />
      : <main className="content-width entry-page"><p role="status">{optionsError || 'Loading private room…'}</p></main>}
  </>
}
