import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { CircleAlert, Clock3, Dices, RotateCcw, UserRound } from 'lucide-react'
import type { Card, Dice, DiceAction, Options, Room } from '../types'
import { competition, ratingClass, styleLabel } from '../types'
import type { RoomAction } from '../hooks/useRoom'
import { Pitch } from './Pitch'
import { ErrorLine } from './Shell'

const cardStatus: Record<Card['status'], string> = {
  AVAILABLE: 'Eligible', PICKED: 'Picked', NO_OPEN_SLOT: 'No open slot', UNVERIFIED: 'Unverified', NEEDED_ELSEWHERE: 'Needed elsewhere',
}
const midfieldPositions = new Set(['AM', 'CM', 'DM', 'LM', 'RM'])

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

function revealPitch(card: HTMLButtonElement) {
  const draft = card.closest('.draft-grid')
  const pitch = draft?.querySelector<HTMLElement>('.pitch-panel')
  if (!pitch || getComputedStyle(pitch).order !== '-1') return
  const controls = draft?.querySelector('.dice-controls')
  const stickyHeight = controls && getComputedStyle(controls).position === 'sticky'
    ? controls.getBoundingClientRect().height : 0
  const bounds = pitch.getBoundingClientRect()
  if (bounds.top < stickyHeight || bounds.bottom > window.innerHeight) {
    window.scrollTo({ top: window.scrollY + bounds.top - stickyHeight - 8 })
  }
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
  const selectedCard = useRef<HTMLButtonElement | null>(null)
  const current = yourTurn && selection?.turn === dice.turn
    ? dice.draw?.players.find(card => card.id === selection.id && card.status === 'AVAILABLE')
    : undefined
  const moving = me.picks.find(player => player.recordId === movingId)
  const destinations = moving ? me.rearrangements[moving.recordId] ?? [] : []
  const slots = options.formations[me.formation!]
  const labels = competition[room.competition]
  const midfield = me.picks.filter(pick => midfieldPositions.has(pick.position))
  const midfieldRating = midfield.length ? Math.round(midfield.reduce((sum, pick) => sum + pick.rating, 0) / midfield.length) : '—'

  useLayoutEffect(() => {
    const card = selectedCard.current
    selectedCard.current = null
    if (card) revealPitch(card)
  }, [selection])

  function roll(action: DiceAction) {
    setSelection(undefined)
    void act('dice', { action })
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
    <div className="draft-header">
      <div><p className="eyebrow">Private tournament</p><h1>Room {room.code}</h1></div>
      <div className="turn-banner" aria-live="polite"><strong className={yourTurn ? 'your-turn' : ''}>
        {yourTurn ? 'Your turn' : active.name + ' is drafting'}</strong>
        <span>Round {Math.floor(dice.turn / room.participants.length) + 1} of 11</span>
        {!active.connected && <span>Disconnected</span>}
        {upNext && <span>You're up next</span>}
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
        <div className="panel-heading"><h2>Squad draw</h2><span>{labels.subtitle}</span></div>
        <DiceControls dice={dice} seconds={room.seconds} yourTurn={yourTurn} busy={busy} offset={offset} labels={labels} roll={roll} refresh={refresh} />
        {yourTurn && dice.draw && <div className="squad-list">
          <div className="squad-heading"><h3>Historical squad <span>({dice.draw.players.length})</span></h3>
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
              if (event.detail > 0) selectedCard.current = event.currentTarget
              setMovingId(undefined)
              setSelection({ turn: dice.turn, id: card.id })
            }}>
            <PlayerPortrait files={card.portraits} />
            <span className="player-summary"><strong>{card.name ?? 'Unresolved player'}</strong>
              <small>{card.number !== null && '#' + card.number + ' '}{card.positions.join('/') || 'Position unverified'}</small></span>
            <span className={'card-status' + (card.status === 'AVAILABLE' ? ' eligible' : '')}>{cardStatus[card.status]}</span>
            <b className="player-rating">{card.rating}</b>
          </button>)}
        </div>}
      </section>
      <section className="panel pitch-panel">
        <div className="panel-heading"><div><h2>Your XI <span>{me.pickCount}/11</span></h2>
          <p>{me.formation} · {me.style && styleLabel[me.style]}</p></div>
          <div className="overall-rating"><span>Team rating</span><strong>{me.ratings?.overall ?? '—'}</strong></div>
        </div>
        <dl className="rating-grid">
          <div><dt><abbr title="Attack">ATT</abbr></dt><dd>{me.ratings?.attack ?? '—'}</dd></div>
          <div><dt><abbr title="Midfield">MID</abbr></dt><dd>{midfieldRating}</dd></div>
          <div><dt><abbr title="Defense">DEF</abbr></dt><dd>{me.ratings?.defense ?? '—'}</dd></div>
        </dl>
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
        <div className="panel-heading"><h2>Draft progress</h2><span>Opponent squads are private</span></div>
        <ol className="progress-list">{room.participants.map(member => <li key={member.id} className={member.id === active.id ? 'active' : ''}>
          <span>{member.name}{!member.connected && ' · Offline'}</span><strong>{member.pickCount}/11</strong></li>)}</ol>
      </section>
    </div>
  </main>
}

function DiceControls({ dice, seconds, yourTurn, busy, offset, labels, roll, refresh }: {
  dice: Dice; seconds: number; yourTurn: boolean; busy: boolean; offset: number; labels: { team: string; edition: string }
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
    <progress className="dice-time" aria-label="Dice time remaining" max={seconds} value={dice.locked ? 0 : Math.min(remaining, seconds)} />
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
