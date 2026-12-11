import { Radio, WifiOff } from 'lucide-react'
import type { ReactNode } from 'react'
import { Link } from 'react-router-dom'

export function Header({ connected }: { connected?: boolean }) {
  return <header className="site-header"><div className="site-header-inner">
    <Link className="brand" to="/"><span className="crest" aria-hidden="true">FV</span>FootballVerse</Link>
    <nav aria-label="Main navigation">
      <Link className="nav-link" to="/#how">How to play</Link>
    </nav>
    {connected !== undefined && <span role="status" className={connected ? 'connection live' : 'connection'}>
      {connected ? <Radio size={15} /> : <WifiOff size={15} />}{connected ? 'Room live' : 'Reconnecting'}
    </span>}
  </div></header>
}

export function Footer() {
  return <footer className="footer content-width"><Link className="footer-brand" to="/">FootballVerse</Link>
    <span>No login required</span>
  </footer>
}

export function ErrorLine({ children }: { children: ReactNode }) {
  return children ? <p className="notice" role="alert">{children}</p> : null
}
