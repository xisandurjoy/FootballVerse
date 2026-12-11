import { useEffect, useState } from 'react'
import { ArrowRight, Dices, Globe2, Shirt, Trophy } from 'lucide-react'
import { Link, useLocation } from 'react-router-dom'
import { Header, Footer } from '../components/Shell'
import { api, ApiError, clearRoomSession, getToken, savedRoomCodes } from '../api'
import type { Room } from '../types'

const steps = [
  { icon: Dices, title: 'Roll the dice', text: 'Draw a historic World Cup or club squad.' },
  { icon: Shirt, title: 'Draft your eleven', text: 'Pick a player and place them in a compatible position.' },
  { icon: Trophy, title: 'Play for the cup', text: 'Complete your XI to enter the simulated knockout cup.' },
]
export function Home() {
  const { hash } = useLocation()
  const [rejoinCode, setRejoinCode] = useState<string>()
  useEffect(() => { if (hash === '#how') document.getElementById('how')?.scrollIntoView() }, [hash])
  useEffect(() => {
    let pending: AbortController | undefined
    async function findRoom() {
      pending?.abort()
      const { signal } = pending = new AbortController()
      for (const code of savedRoomCodes()) {
        const token = getToken(code)
        if (!token) continue
        try {
          await api<Room>('/' + code, { token, signal })
        } catch (reason) {
          if (signal.aborted) return
          if (reason instanceof ApiError && [403, 404].includes(reason.status)) {
            clearRoomSession(code, token)
            continue
          }
          // Keep access to the saved room while the network or server is unavailable.
        }
        if (!signal.aborted && getToken(code) === token) {
          setRejoinCode(code)
          return
        }
      }
      if (!signal.aborted) setRejoinCode(undefined)
    }
    void findRoom()
    window.addEventListener('storage', findRoom)
    window.addEventListener('pageshow', findRoom)
    window.addEventListener('online', findRoom)
    return () => {
      pending?.abort()
      window.removeEventListener('storage', findRoom)
      window.removeEventListener('pageshow', findRoom)
      window.removeEventListener('online', findRoom)
    }
  }, [])
  return <><Header /><main className="content-width home-page">
    <section className="hero">
      <p className="eyebrow">Private football draft</p>
      <h1>Build your XI.</h1>
      <p className="hero-description">Draft legendary players and challenge your friends.</p>
      <img className="stadium-art" src={import.meta.env.BASE_URL + 'stadium.webp'}
        srcSet={import.meta.env.BASE_URL + 'stadium-small.webp 660w, ' + import.meta.env.BASE_URL + 'stadium.webp 1320w'}
        sizes="(max-width: 700px) calc(100vw - 28px), (max-width: 840px) calc(100vw - 40px), min(1100px, calc(100vw - 72px))"
        alt="" width={1320} height={440} fetchPriority="high" decoding="async" />
      <div className="hero-actions">
        <div><Link to="/create" className="button button-primary">Create room</Link><p>Start a private draft with friends.</p></div>
        <div><Link to="/join" className="button button-outline">Join room</Link><p>Enter a room code to join a draft.</p></div>
      </div>
      {rejoinCode && <Link to={'/room/' + rejoinCode} className="rejoin-link">Rejoin Room <ArrowRight size={16} /></Link>}
    </section>
    <section aria-label="Football modes and tournament sizes" className="home-modes">
      <div className="mode-strip">
        <div><Globe2 size={38} strokeWidth={1.4} /><div><h2>Nation</h2><p>World Cup · 1970–2026</p></div></div>
        <div><Trophy size={38} strokeWidth={1.4} /><div><h2>Club</h2><p>European Cup / UCL</p></div></div>
      </div>
      <p className="tournament-sizes">2, 4, 8 or 16 players <span aria-hidden="true">·</span> Knockout tournaments</p>
    </section>
    <section id="how" className="how" aria-label="How to play"><div className="steps">
      {steps.map(({icon: Icon, title, text}) => <article key={title}><Icon size={25} /><h3>{title}</h3><p>{text}</p></article>)}
    </div></section>
  </main><Footer /></>
}
