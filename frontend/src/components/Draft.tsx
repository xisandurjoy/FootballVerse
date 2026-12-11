import { useEffect, useState } from 'react'
import { CircleAlert, Clock3, Dices, ListOrdered, RotateCcw, Shirt, UserRound } from 'lucide-react'
import type { Card, Dice, DiceAction, Options, Room } from '../types'
import { competition, ratingClass, styleLabel } from '../types'
import type { RoomAction } from '../hooks/useRoom'
import { Pitch } from './Pitch'
import { ErrorLine } from './Shell'

const cardStatus: Record<Card['status'], string> = {
  AVAILABLE: '', PICKED: 'Picked', NO_OPEN_SLOT: 'No open slot', UNVERIFIED: 'Unverified', NEEDED_ELSEWHERE: 'Needed elsewhere',
}

function PlayerPortrait({ files }: { files: string[] }) {
  const [failed, setFailed] = useState<string[]>([])
  const file = files.find(candidate => !failed.includes(candidate))
  return <span className="player-portrait" aria-hidden="true">
    {file
      ? <img key={file} src={file.startsWith('https://') ? file : import.meta.env.BASE_URL + 'portraits/' + file}
          alt="" width={48} height={48} loading="lazy" decoding="async" referrerPolicy="no-referrer"
          onError={() => setFailed(previous => [...previous, file])} />
      : <UserRound size={26} fill="currentColor" strokeWidth={1.5} />}
  </span>
}

export function Draft({ room, options, act, busy, offset, refresh }: {
  room: Room; options: Options; act: RoomAction; busy: boolean; offset: number; refresh: () => Promise<void>
}) {
  const dice = room.dice!
  const active = room.participants.find(member => member.id === dice.activeId)!
  const me = room.participants.find(member => member.id === room.you)!
  const yourTurn = room.you === active.id
  const nextTurn = dice.turn + 1
  const upNext = !yourTurn && nextTurn < room.participants.length * 11
    && room.participants[nextTurn % room.participants.length]?.id === room.you
  const canPick = yourTurn && dice.picksOpen && !busy
  const [selection, setSelection] = useState<{ turn: number; id: string }>()
  const [movingId, setMovingId] = useState<string>()
  const current = yourTurn && selection?.turn === dice.turn
    ? dice.draw?.players.find(card => card.id === selection.id && card.status === 'AVAILABLE')
    : undefined
  const moving = me.picks.find(player => player.recordId === movingId)
  const destinations = moving ? me.rearrangements[moving.recordId] ?? [] : []
  const slots = options.formations[me.formation!]
  const labels = competition[room.competition]

  function roll(action: DiceAction) {
    setSelection(undefined)
    void act('dice', { action })
  }
  function revealPitch(card: HTMLButtonElement) {
    const draft = card.closest('.draft-grid')
    const pitch = draft?.querySelector<HTMLElement>('.pitch-panel')
    if (!pitch || getComputedStyle(pitch).order !== '-1') return
    requestAnimationFrame(() => {
      if (!pitch.isConnected) return
      const controls = draft?.querySelector('.dice-controls')
      const stickyHeight = controls && getComputedStyle(controls).position === 'sticky'
        ? controls.getBoundingClientRect().height : 0
      const bounds = pitch.getBoundingClientRect()
      if (bounds.top < stickyHeight || bounds.bottom > window.innerHeight) {
        window.scrollTo({ top: window.scrollY + bounds.top - stickyHeight - 8 })
      }
    })
  }
  async function selectSlot(slot: number) {
    if (busy) return
    if (moving && destinations.includes(slot)) {
      if (await act('rearrange', { recordId: moving.recordId, slot })) setMovingId(undefined)
      return
    }
    const player = me.picks.find(pick => pick.slot === slot)
    if (player) {
      setSelection(undefined)
      setMovingId(movingId === player.recordId ? undefined : player.recordId)
    } else if (canPick && current?.slots.includes(slot)) {
      void act('pick', { recordId: current.id, slot })
    }
  }

  return <main className="content-width draft-page">
    <div className="draft-header"><div><p className="eyebrow">{labels.subtitle} · ROOM {room.code}</p><h1>Draft room</h1></div>
      <div className="turn-banner" aria-live="polite">
        <span className="red-dot" /> <span className="turn-status">ON THE CLOCK</span>
        <span>{yourTurn ? 'Your turn' : active.name}</span>
        {!active.connected && <span className="turn-offline">Disconnected</span>}
        {upNext && <strong className="next-turn">YOU'RE UP NEXT</strong>}
      </div>
    </div>
    {room.availabilityError && <div className="room-notice">
      <ErrorLine>{room.availabilityError}</ErrorLine>
      {me.host && <button type="button" className="button button-outline" disabled={busy}
        onClick={() => {
          if (window.confirm('Clear the picks and return everyone to the lobby?')) void act('recover')
        }}>Reset draft and return to lobby</button>}
    </div>}
    <div className="draft-grid">
      <section className="panel dice-panel">
        <div className="panel-heading"><h2>Squad draw</h2><span>TURN {dice.turn + 1}</span></div>
        <DiceControls dice={dice} yourTurn={yourTurn} busy={busy} offset={offset} labels={labels} roll={roll} refresh={refresh} />
        {yourTurn && dice.draw && <div className="squad-list">
          <div className="squad-heading"><h3>Historical squad</h3>
            <span>
              {dice.draw.players.some(card => card.portraits.some(photo => photo.startsWith('v4/'))) &&
                <a href={import.meta.env.BASE_URL + 'portraits/v4/credits.txt'} target="_blank" rel="noreferrer">Portrait credits</a>}
              {dice.draw.players.some(card => card.portraits.some(photo => !photo.startsWith('v4/'))) &&
                <a href={import.meta.env.BASE_URL + 'portraits/archive-credits.txt'} target="_blank" rel="noreferrer">Archive credits</a>}
            </span>
          </div>
          {dice.draw.players.map(card => <button key={card.id} type="button"
            disabled={!canPick || card.status !== 'AVAILABLE'}
            className={'player-card ' + ratingClass(card.rating) + (current?.id === card.id ? ' selected' : '')}
            aria-pressed={current?.id === card.id} onClick={event => {
              setMovingId(undefined)
              setSelection({ turn: dice.turn, id: card.id })
              if (event.detail > 0) revealPitch(event.currentTarget)
            }}>
            <PlayerPortrait files={card.portraits} />
            <span className="player-summary"><strong>{card.name ?? 'Unresolved player'}</strong>
              <small>{card.number !== null && '#' + card.number + ' '}{card.positions.join('/') || 'Position unverified'}</small></span>
            {cardStatus[card.status] && <span className="card-status">{cardStatus[card.status]}</span>}
            <b className="player-rating">{card.rating}</b>
          </button>)}
        </div>}
      </section>
      <section className="panel pitch-panel">
        <div className="panel-heading"><h2><Shirt size={20} /> Your pitch</h2>
          <span>{me.formation}</span>
        </div>
        <Pitch slots={slots} picks={me.picks} highlighted={busy ? [] : moving ? destinations : canPick ? current?.slots : []}
          onSlot={selectSlot} rearrange={!busy} selectedSlot={moving?.slot} />
        <p className="pitch-hint" aria-live="polite">
          {moving ? (destinations.length ? 'Choose a highlighted slot to move or swap ' + moving.name + '.'
            : 'No compatible moves or swaps for ' + moving.name + '.')
            : current ? 'Place ' + current.name + ' in a highlighted position.'
            : !yourTurn ? 'Select a player on your pitch to move or swap positions.'
            : !dice.draw ? 'Roll to draw a historical squad.'
            : dice.emergency ? 'No selectable players in this squad. Use emergency dice.' : 'Select a player, then choose a position on the pitch.'}
        </p>
      </section>
      <section className="panel draft-progress">
        <div className="panel-heading"><h2>Your Starting XI</h2><span>{me.pickCount}/11</span></div>
        <div className="team-meta"><strong>{me.name}</strong><span>{me.formation} · {me.style && styleLabel[me.style]}</span></div>
        <dl className="rating-grid">{Object.entries(me.ratings!).map(([key, value]) => <div key={key}><dt>{key}</dt><dd>{value ?? '—'}</dd></div>)}</dl>
        <ol className="xi-list">{slots.map(slot => {
          const player = me.picks.find(pick => pick.slot === slot.id)
          return <li key={slot.id}><span>{slot.position}</span><strong className={player ? ratingClass(player.rating) : ''}>{player?.name ?? '—'}</strong><b>{player?.rating}</b></li>
        })}</ol>
        <h3 className="progress-title"><ListOrdered size={18} /> Draft progress</h3>
        <ol className="progress-list">{room.participants.map(member => <li key={member.id} className={member.id === active.id ? 'active' : ''}>
          <span>{member.name}{!member.connected && ' · Offline'}</span><strong>{member.pickCount}/11</strong></li>)}</ol>
      </section>
    </div>
  </main>
}

function DiceControls({ dice, yourTurn, busy, offset, labels, roll, refresh }: {
  dice: Dice; yourTurn: boolean; busy: boolean; offset: number; labels: { team: string; edition: string }
  roll: (action: DiceAction) => void; refresh: () => Promise<void>
}) {
  const [clock, setClock] = useState(Date.now())
  const remaining = Math.max(0, Math.ceil((dice.deadline - clock - offset) / 1000))
  useEffect(() => {
    let ticker: number | undefined
    const deadline = dice.deadline - offset
    function tick() {
      const now = Date.now()
      setClock(now)
      const left = deadline - now
      if (left > 0) ticker = window.setTimeout(tick, left % 1000 || 1000)
    }
    tick()
    const atDeadline = deadline - Date.now()
    const timer = yourTurn && atDeadline > 0 ? window.setTimeout(() => void refresh(), atDeadline + 120) : undefined
    return () => { window.clearTimeout(ticker); window.clearTimeout(timer) }
  }, [dice.deadline, offset, yourTurn, refresh])

  return <div className="dice-controls">
    <div className="timer-row"><span><Clock3 size={19} /> {dice.locked ? 'Normal skips closed' : remaining > 0 ? 'Dice timer' : 'Dice time ended'}</span><strong>{dice.locked ? '—' : remaining + 's'}</strong></div>
    {dice.draw ? <>
      <div className="draw-label"><span>{dice.draw.teamCode}</span><div><h3>{dice.draw.team}</h3><p>{labels.edition} {dice.draw.edition}</p></div></div>
      {yourTurn && <><div className="skip-row"><span>Skips remaining</span><strong>{dice.skips}/3</strong></div>
      <div className="skip-buttons">
        <button className="button button-small button-outline" disabled={busy || remaining === 0 || !dice.anotherTeam} onClick={() => roll('TEAM')}><RotateCcw size={15} /> Another {labels.team}</button>
        <button className="button button-small button-outline" disabled={busy || remaining === 0 || !dice.anotherEdition} onClick={() => roll('EDITION')}><RotateCcw size={15} /> Another {labels.edition}</button>
      </div>
      {dice.emergency && <button className="button button-gold emergency" disabled={busy} onClick={() => roll('EMERGENCY')}><CircleAlert size={18} /> Emergency dice</button>}
      </>}
    </> : yourTurn ? <button className="button button-primary full" disabled={busy} onClick={() => roll('ROLL')}><Dices size={20} /> {remaining ? 'Roll dice' : 'Roll default dice'}</button>
      : <p className="muted">Waiting for the draw.</p>}
  </div>
}
