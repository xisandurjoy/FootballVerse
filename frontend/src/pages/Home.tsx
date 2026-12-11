import { useEffect, useState } from 'react'
import { ArrowDown, ArrowRight, ClipboardList, Dices, Globe2, Shield, Trophy, Users } from 'lucide-react'
import { Link, useLocation } from 'react-router-dom'
import { Header, Footer } from '../components/Shell'
import { Pitch, sampleSlots } from '../components/Pitch'
import { api, ApiError, clearRoomSession, getToken, savedRoomCodes } from '../api'
import type { Room } from '../types'

const steps = [
  { icon: Users, title: 'Invite your friends', text: 'Create a private room, share the code, and choose a formation and playing style.' },
  { icon: Dices, title: 'Draft your eleven', text: 'Roll for a club season or World Cup squad. Draft one player per turn in a natural position.' },
  { icon: Trophy, title: 'Play for the cup', text: 'Complete your XI and see who wins the automatically simulated knockout bracket.' },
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
  return <><Header /><main className="content-width">
    <section className="hero">
      <div className="hero-copy">
        <div className="eyebrow"><span className="red-dot" /> PRIVATE FOOTBALL DRAFT</div>
        <h1>Football<span>Verse</span></h1>
        <h2>Roll the dice.<br />Build your XI.</h2>
        <p>Draft from football history, build your starting eleven, and face your friends in a knockout cup.</p>
        <div className="hero-actions">
          <Link to="/play" className="button button-primary hero-cta"><Dices size={24} /> Play with friends <ArrowRight size={23} /></Link>
          {rejoinCode && <Link to={'/room/' + rejoinCode} className="button button-outline">Rejoin Room <ArrowRight size={18} /></Link>}
        </div>
        <div className="quick-actions"><Link to="/create">Create room <ArrowRight size={14} /></Link><Link to="/join">Join room <ArrowRight size={14} /></Link></div>
      </div>
      <div className="tactics-card">
        <div className="tactics-header"><span><ClipboardList size={17} /> THE STARTING XI</span><strong>4–3–3</strong></div>
        <Pitch slots={sampleSlots} preview />
        <div className="tactics-footer"><span><span className="red-dot" /> TACTICS BOARD</span><span>11 POSITIONS</span></div>
      </div>
    </section>
    <div className="mode-strip"><span><Globe2 size={18} /> FIFA World Cup</span><span><Shield size={18} /> European Cup / UCL</span><a href="#how">How to play <ArrowDown size={16} /></a></div>
    <section id="how" className="how"><h2>How to play</h2><div className="steps">
      {steps.map(({icon: Icon, title, text}) => <article key={title}><Icon size={25} /><h3>{title}</h3><p>{text}</p></article>)}
    </div></section>
  </main><Footer /></>
}
