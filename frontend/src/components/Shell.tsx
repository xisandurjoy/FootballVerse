import { CircleDot, ArrowUpRight, BookOpen, Radio, WifiOff } from 'lucide-react'
import type { ReactNode } from 'react'
import { Link } from 'react-router-dom'

export function Crest({ light = false }: { light?: boolean }) {
  return <span className={'crest' + (light ? ' crest-light' : '')}><CircleDot size={23} strokeWidth={2.5} aria-hidden="true" /></span>
}

export function Header({ connected }: { connected?: boolean }) {
  return <header className="site-header"><div className="site-header-inner">
    <Link className="brand" to="/"><Crest /><span>Football<span>Verse</span><small>THE HISTORICAL DRAFT</small></span></Link>
    <nav aria-label="Main navigation">
      <Link className="nav-link" to="/#how"><BookOpen size={16} /> <span>How to play</span></Link>
      <Link className="button button-small button-outline" to="/play">Private rooms <ArrowUpRight size={16} /></Link>
    </nav>
    {connected !== undefined && <span role="status" className={connected ? 'connection live' : 'connection'}>
      {connected ? <Radio size={15} /> : <WifiOff size={15} />}{connected ? 'Room live' : 'Reconnecting'}
    </span>}
  </div></header>
}

export function Footer() {
  return <footer className="footer content-width"><Link className="footer-brand" to="/"><Crest /> FootballVerse</Link>
    <span>Historical football draft &amp; simulation</span><Link to="/#how">Rules <ArrowUpRight size={14} /></Link>
  </footer>
}

export function ErrorLine({ children }: { children: ReactNode }) {
  return children ? <p className="notice" role="alert">{children}</p> : null
}
