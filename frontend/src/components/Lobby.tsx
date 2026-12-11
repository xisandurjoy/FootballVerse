import { useState } from 'react'
import type { FormEvent } from 'react'
import { ArrowRight, Check, Clipboard, Crown, Link2, UserRound, UserRoundX } from 'lucide-react'
import type { Member, Options, Room, Style } from '../types'
import { competition, styleLabel } from '../types'
import type { RoomAction } from '../hooks/useRoom'
import { Pitch } from './Pitch'
import { ErrorLine } from './Shell'

export function Lobby({ room, options, act, busy }: { room: Room; options: Options; act: RoomAction; busy: boolean }) {
  const me = room.participants.find(member => member.id === room.you)!
  const [copyStatus, setCopyStatus] = useState('')
  const invite = location.origin + '/room/' + room.code
  async function copy(value: string, status: string) {
    try { await navigator.clipboard.writeText(value); setCopyStatus(status) }
    catch { setCopyStatus('You can still select and copy the invite link.') }
  }

  return <main className="content-width room-page">
    <div className="room-heading"><div><p className="eyebrow"><span className="red-dot" /> PRIVATE ROOM</p><h1>Room lobby</h1></div>
      <div className="invite"><span>INVITE CODE</span><strong>{room.code}</strong><button type="button" className="button button-small button-outline" onClick={() => void copy(room.code, 'Room code copied')}><Clipboard size={16} /> Copy code</button></div>
    </div>
    <div className="room-facts"><span>{competition[room.competition].subtitle}</span><span>{room.format === 'FINAL' ? 'Cup Final' : 'Knockout Tournament'}</span>
      <span>{room.participants.length}/{room.capacity} players</span><span>{room.seconds}s dice timer</span></div>
    <div className="invite-link"><Link2 size={15} /><input onFocus={event => event.target.select()} readOnly aria-label="Invite link" value={invite} />
      <button type="button" className="button button-small button-outline" onClick={() => void copy(invite, 'Invite link copied')}>Copy link</button>
      <span role="status">{copyStatus}</span></div>
    <div className="lobby-grid">
      <TeamSettings key={[me.id, me.name, me.formation, me.style].join('|')} member={me} options={options} act={act} busy={busy} />
      <section className="panel lobby-members">
        <div className="panel-heading"><h2>Participants</h2><span>{room.participants.filter(p => p.ready).length}/{room.capacity} ready</span></div>
        <ol className="member-list">{room.participants.map((member, index) =>
          <li key={member.id} className="member-row">
            <span className="seat">{index + 1}</span>
            <div className="member-name"><strong>{member.name}</strong>{member.host && <Crown size={15} aria-label="Host" />}{member.id === room.you && <small>YOU</small>}
              <span>{member.formation} · {member.style && styleLabel[member.style]}{!member.connected && ' · Disconnected'}</span>
            </div>
            <span className={'ready-mark' + (member.ready ? ' is-ready' : '')}>{member.ready ? 'Ready' : 'Waiting'}</span>
            {me.host && !member.host && <button type="button" className="icon-button" aria-label={'Kick ' + member.name} title={'Kick ' + member.name} disabled={busy} onClick={() => void act('kick/' + member.id)}><UserRoundX size={18} /></button>}
          </li>)}
          {Array.from({ length: room.capacity - room.participants.length }, (_, index) => <li className="member-row empty-seat" key={index}><UserRound size={19} /> Open seat</li>)}
        </ol>
        <ErrorLine>{room.availabilityError}</ErrorLine>
        {me.host ? <button className="button button-primary" disabled={!room.canStart || busy} onClick={() => void act('start')}>Start game <ArrowRight size={18} /></button>
          : <p className="muted">The host starts the draft when every seat is ready.</p>}
      </section>
    </div>
  </main>
}

function TeamSettings({ member, options, act, busy }: { member: Member; options: Options; act: RoomAction; busy: boolean }) {
  const [name, setName] = useState(member.name)
  const [formation, setFormation] = useState(member.formation!)
  const [style, setStyle] = useState(member.style!)
  const dirty = name.trim() !== member.name || formation !== member.formation || style !== member.style
  async function save(event: FormEvent) {
    event.preventDefault()
    if (name.trim()) await act('settings', { name: name.trim(), formation, style }, 'PUT')
  }
  return <section className="panel team-settings">
    <div className="panel-heading"><h2>Your team</h2></div>
    <div className="team-settings-content">
      <form onSubmit={save}>
        <label>Display name<input value={name} onChange={event => setName(event.target.value)} required maxLength={28} autoComplete="off" /></label>
        <label>Formation<select value={formation} onChange={event => setFormation(event.target.value)}>{Object.keys(options.formations).map(value => <option key={value}>{value}</option>)}</select></label>
        <label>Playing style<select value={style} onChange={event => setStyle(event.target.value as Style)}>{Object.entries(styleLabel).map(([value, label]) => <option value={value} key={value}>{label}</option>)}</select></label>
        <button className="button button-outline" type="submit" disabled={busy || !name.trim() || (member.configured && !dirty)}>Save settings</button>
        <button type="button" className={'button ' + (member.ready ? 'button-outline' : 'button-primary')}
          disabled={busy || !member.configured || (!member.ready && dirty)}
          onClick={() => void act('ready', { ready: !member.ready }, 'PUT')}><Check size={18} /> {member.ready ? 'Become unready' : 'Ready'}</button>
      </form>
      <Pitch slots={options.formations[formation]} playingStyle={style} />
    </div>
  </section>
}
