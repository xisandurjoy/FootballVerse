import { LogOut, RotateCcw, Trophy } from 'lucide-react'
import type { Result, Side } from '../types'
import { ErrorLine } from './Shell'

function MatchSide({ side }: { side: Side }) {
  return <div className="match-side">
    <div><span className={side.win ? 'win' : 'loss'} aria-label={side.win ? 'Win' : 'Loss'}>{side.win ? 'W' : 'L'}</span><strong>{side.name}</strong>
      <b>{side.goals}{side.penalties !== null && <small> ({side.penalties})</small>}</b></div>
    {side.scorers.length > 0 && <p>{side.scorers.map(s => s.name + (s.goals > 1 ? ' ×' + s.goals : '')).join(', ')}</p>}
  </div>
}

export function Results({ result, host, rematchReady, pending, error, onLeave, onRematch }: {
  result: Result; host: boolean; rematchReady: boolean; pending: boolean; error: string
  onLeave: () => void; onRematch: () => void
}) {
  return <main className="content-width results-page">
    <div className="champion"><Trophy size={48} strokeWidth={1.7} /><div><p className="eyebrow">CHAMPION</p><h1>{result.championName}</h1></div></div>
    <h2 id="tournament-bracket">Tournament bracket</h2>
    <div className="bracket" role="region" aria-labelledby="tournament-bracket" tabIndex={0}>{result.rounds.map(round => <section className="bracket-round" key={round.name}>
      <h3>{round.name}</h3>{round.matches.map(match => <article className="match panel" key={match.home.id + match.away.id}>
        <MatchSide side={match.home} /><MatchSide side={match.away} />
      </article>)}
    </section>)}</div>
    <div className="results-actions">
      <ErrorLine>{error}</ErrorLine>
      <div>
        <button type="button" className="button button-primary" disabled={pending} onClick={onLeave}><LogOut size={20} /> Leave room</button>
        {(host || rematchReady) && <button type="button" className="button button-outline" disabled={pending} onClick={onRematch}>
          <RotateCcw size={20} /> {host ? 'Play again' : 'Join rematch'}
        </button>}
      </div>
      {rematchReady && !host && <p className="muted" role="status">The host has opened a new lobby.</p>}
    </div>
  </main>
}
