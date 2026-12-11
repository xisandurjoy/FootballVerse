import { useEffect, useState } from 'react'
import type { FormEvent } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { ArrowLeft, ArrowRight, Clock3, Dices, Globe2, KeyRound, Shield, Trophy } from 'lucide-react'
import { api, ApiError, clearRoomSession, errorText, getToken, rememberGuest } from '../api'
import { competition } from '../types'
import type { Competition, Guest, Options } from '../types'
import { ErrorLine, Header } from '../components/Shell'

export function Play() {
  return <><Header /><main className="content-width entry-page">
    <Link to="/" className="back"><ArrowLeft size={16} /> Home</Link>
    <h1>Play with friends</h1><p className="lede">Host a knockout cup or enter a friend’s private room.</p>
    <div className="play-grid">
      <Link className="play-card" to="/create"><Dices size={31} /><h2>Create room</h2><p>Choose a competition, group size, and dice timer.</p><span>Host a room <ArrowRight size={18} /></span></Link>
      <Link className="play-card" to="/join"><KeyRound size={31} /><h2>Join room</h2><p>Enter the eight-character invite code from your host.</p><span>Use a code <ArrowRight size={18} /></span></Link>
    </div>
  </main></>
}

export function CreateRoom() {
  const [mode, setMode] = useState<Competition>('WORLD_CUP')
  const [capacity, setCapacity] = useState(2)
  const [seconds, setSeconds] = useState(30)
  const [options, setOptions] = useState<Options>()
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(true)
  const [busy, setBusy] = useState(false)
  const navigate = useNavigate()

  function loadOptions(signal?: AbortSignal) {
    setLoading(true)
    setError('')
    void api<Options>('/options', { signal }).then(setOptions).catch(reason => {
      if (!signal?.aborted) setError(errorText(reason))
    }).finally(() => { if (!signal?.aborted) setLoading(false) })
  }
  useEffect(() => {
    const request = new AbortController()
    loadOptions(request.signal)
    return () => request.abort()
  }, [])

  const supported = options?.availability[mode]?.[capacity]
  async function create(event: FormEvent) {
    event.preventDefault()
    if (busy || !supported) return
    setBusy(true)
    setError('')
    try {
      const guest = await api<Guest>('', { method: 'POST', body: { competition: mode, format: capacity === 2 ? 'FINAL' : 'KNOCKOUT', capacity, seconds } })
      rememberGuest(guest)
      navigate('/room/' + guest.code)
    } catch (reason) { setError(errorText(reason)) }
    finally { setBusy(false) }
  }

  return <><Header /><main className="content-width entry-page"><Link to="/play" className="back"><ArrowLeft size={16} /> Private rooms</Link>
    <h1>Create room</h1><p className="lede">Set the rules for your private draft.</p>
    <form className="setup panel" onSubmit={create}>
      <fieldset><legend><Globe2 size={19} /> Game mode</legend><div className="choice-grid two">
        {(['WORLD_CUP', 'UCL'] as const).map(value => <label className="choice" key={value}><input type="radio" name="mode" checked={value === mode} onChange={() => setMode(value)} />
          <span><strong>{competition[value].name}</strong><small>{competition[value].subtitle}</small></span></label>)}
      </div></fieldset>
      <fieldset><legend><Trophy size={19} /> Competition format</legend><div className="choice-grid four">
        {[2, 4, 8, 16].map(value => <label className="choice" key={value}><input type="radio" name="format" checked={value === capacity} onChange={() => setCapacity(value)} />
          <span><strong>{value} players</strong><small>{value === 2 ? 'Cup final' : 'Knockout'}</small></span></label>)}
      </div></fieldset>
      <fieldset><legend><Clock3 size={19} /> Dice turn duration</legend><div className="choice-grid three">
        {[20, 30, 60].map(value => <label className="choice" key={value}><input type="radio" name="seconds" checked={value === seconds} onChange={() => setSeconds(value)} />
          <span><strong>{value} seconds</strong></span></label>)}
      </div></fieldset>
      <ErrorLine>{error || (supported === false ? 'Dataset availability: this archive has too few verified natural-position players for this format.' : '')}</ErrorLine>
      {!options && !loading && <button type="button" className="button button-outline" onClick={() => loadOptions()}>Retry availability check</button>}
      <button type="submit" className="button button-primary" disabled={!supported || busy}>{loading ? 'Checking dataset…' : busy ? 'Creating room…' : 'Create private room'} <ArrowRight size={19} /></button>
    </form>
  </main></>
}

export function JoinRoom({ initialCode = '', onJoined }: { initialCode?: string; onJoined?: (guest: Guest) => void }) {
  const [code, setCode] = useState(initialCode)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState(false)
  const navigate = useNavigate()

  async function join(event: FormEvent) {
    event.preventDefault()
    const clean = code.trim().toUpperCase()
    if (!/^[A-Z2-9]{8}$/.test(clean)) { setError('Enter the eight-character room code.'); return }
    if (busy) return
    setBusy(true)
    setError('')
    const token = getToken(clean)
    try {
      const guest = await api<Guest>('/' + clean + '/join', { method: 'POST', token })
      rememberGuest(guest)
      if (onJoined) onJoined(guest)
      else navigate('/room/' + guest.code)
    } catch (reason) {
      if (token && reason instanceof ApiError && [403, 404].includes(reason.status)) clearRoomSession(clean, token)
      setError(errorText(reason))
    }
    finally { setBusy(false) }
  }

  return <><Header /><main className="content-width entry-page"><Link to="/play" className="back"><ArrowLeft size={16} /> Private rooms</Link>
    <h1>Join room</h1><p className="lede">Enter the code from your host.</p>
    <form className="panel join-form" onSubmit={join}>
      <label htmlFor="invite-code"><Shield size={17} /> Room code</label>
      <input id="invite-code" className="code-input" value={code} autoComplete="off" autoCapitalize="characters" spellCheck={false}
        onChange={event => setCode(event.target.value.toUpperCase())} placeholder="XXXXXXXX" maxLength={8} required />
      <ErrorLine>{error}</ErrorLine>
      <button type="submit" className="button button-primary" disabled={busy}>{busy ? 'Joining…' : 'Join private room'} <ArrowRight size={19} /></button>
    </form></main></>
}
