import { useState } from 'react'
import { LogOut, RotateCcw, Trophy } from 'lucide-react'
import type { Member, Portraits, Result, Side, Slot } from '../types'
import { Pitch } from './Pitch'
import { ErrorLine } from './Shell'

function MatchSide({ side }: { side: Side }) {
  return <span className="match-side">
    <span className={side.win ? 'win' : 'loss'} aria-label={side.win ? 'Win' : 'Loss'}>{side.win ? 'W' : 'L'}</span>
    <strong>{side.name}</strong><b>{side.goals}{side.penalties !== null && <small> ({side.penalties})</small>}</b>
  </span>
}

export function Results({ result, members, squad, host, rematchReady, pending, error, onLeave, onRematch }: {
  result: Result; members: Member[]; host: boolean; rematchReady: boolean; pending: boolean; error: string
  squad?: { member: Member; slots: Slot[]; portraits?: Portraits }
  onLeave: () => void; onRematch: () => void
}) {
  const [selected, setSelected] = useState({ round: result.rounds.length - 1, match: 0 })
  const round = result.rounds[selected.round]
  const { home, away } = round.matches[selected.match]
  return <main className="content-width results-page">
    <div className="champion"><Trophy size={38} strokeWidth={1.6} /><div><p className="eyebrow">Tournament champion</p><h1>{result.championName}</h1></div></div>
    <section className="scoreboard panel" aria-label={round.name + ' match result'}>
      <div className="scoreboard-summary">
        <p className="eyebrow">{round.name} · Full time</p>
        <div className="scoreline" aria-label={home.name + ' ' + home.goals + ', ' + away.name + ' ' + away.goals}>
          {home.goals}<span aria-hidden="true">–</span>{away.goals}
        </div>
        {home.penalties != null && away.penalties != null && <p>Penalties {home.penalties}–{away.penalties}</p>}
      </div>
      <div className="scoreboard-teams">{[home, away].map(side => {
        const ratings = members.find(member => member.id === side.id)?.ratings
        return <div className="scoreboard-team" key={side.id}>
          <div className="scoreboard-name"><h2>{side.name}</h2>{side.win && <span>Winner</span>}</div>
          {ratings && <p className="match-ratings">Team <b>{ratings.overall ?? '—'}</b> <span>ATT <b>{ratings.attack ?? '—'}</b></span> <span>DEF <b>{ratings.defense ?? '—'}</b></span></p>}
          {side.scorers.length > 0 && <ul>{side.scorers.map(scorer => <li key={scorer.name}>{scorer.name}{scorer.goals > 1 ? ' ×' + scorer.goals : ''}</li>)}</ul>}
        </div>
      })}</div>
    </section>
    <h2 id="tournament-bracket">Tournament bracket</h2>
    <div className="bracket" role="region" aria-labelledby="tournament-bracket" tabIndex={0}>{result.rounds.map((round, roundIndex) => <section className="bracket-round" key={round.name}>
      <h3>{round.name}</h3>{round.matches.map((match, matchIndex) => <button type="button" className="match panel" key={match.home.id + match.away.id}
        aria-pressed={selected.round === roundIndex && selected.match === matchIndex}
        onClick={() => {
          setSelected({ round: roundIndex, match: matchIndex })
          document.querySelector('.scoreboard')?.scrollIntoView({ block: 'nearest' })
        }}>
        <MatchSide side={match.home} /><MatchSide side={match.away} />
      </button>)}
    </section>)}</div>
    {squad && <details className="final-squad panel">
      <summary>Your final squad · {squad.member.formation}</summary>
      <Pitch slots={squad.slots} picks={squad.member.picks} playingStyle={squad.member.style ?? 'BALANCED'} portraits={squad.portraits} />
    </details>}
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
