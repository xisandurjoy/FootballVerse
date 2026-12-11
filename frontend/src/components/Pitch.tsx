import { useState } from 'react'
import { UserRound } from 'lucide-react'
import type { Pick, Portraits, Slot, Style } from '../types'
import { ratingClass } from '../types'

type PitchSelection = { name: string; positions: string; rating: number; portraits: string[] }

const none: string[] = []
const styleOffset = { BALANCED: 0, ATTACKING: -3.5, DEFENSIVE: 3.5 }

export function PlayerPortrait({ files, className = 'player-portrait' }: { files: string[]; className?: string }) {
  const [failed, setFailed] = useState<string[]>([])
  const file = files.find(candidate => !failed.includes(candidate))
  return <span className={className} aria-hidden="true">
    {file
      ? <img key={file} src={file.startsWith('https://') ? file : import.meta.env.BASE_URL + 'portraits/' + file}
          alt="" width={48} height={48} loading="lazy" decoding="async" referrerPolicy="no-referrer"
          onError={() => setFailed(previous => [...previous, file])} />
      : <UserRound size={26} fill="currentColor" strokeWidth={1.5} />}
  </span>
}

export function Pitch({ slots, picks = [], highlighted = [], onSlot, rearrange = false, selectedSlot,
  playingStyle = 'BALANCED', portraits, selection }: {
  slots: Slot[]; picks?: Pick[]; highlighted?: number[]; onSlot?: (slot: number) => void
  rearrange?: boolean; selectedSlot?: number; playingStyle?: Style; portraits?: Portraits; selection?: PitchSelection
}) {
  const images = picks.flatMap(pick => portraits?.[pick.playerId] ?? none)
  return <>
    <div className={'pitch' + (onSlot || picks.length ? ' pitch-lineup' : '')} role="group" aria-label="Formation pitch">
      <div className="pitch-markings" aria-hidden="true">
        <i className="halfway" /><i className="centre" /><i className="circle" />
        <i className="box box-top" /><i className="box box-bottom" /><i className="six six-top" /><i className="six six-bottom" />
        <i className="penalty-spot penalty-top" /><i className="penalty-spot penalty-bottom" />
        <i className="pitch-corner corner-tl" /><i className="pitch-corner corner-tr" />
        <i className="pitch-corner corner-bl" /><i className="pitch-corner corner-br" />
      </div>
      {slots.map(slot => {
        const pick = picks.find(player => player.slot === slot.id)
        const target = highlighted.includes(slot.id)
        const selected = selectedSlot === slot.id
        const y = slot.y + (slot.position === 'GK' ? 0 : styleOffset[playingStyle])
        const captionAbove = pick && slots.some(next => next.y > slot.y && next.y - slot.y < 15 && Math.abs(next.x - slot.x) < 18)
        const label = slot.position + ', slot ' + (slot.id + 1)
        return <div className="pitch-position" key={slot.id} style={{ left: slot.x + '%', top: y + '%' }}>
          <button type="button" disabled={!onSlot || (!target && !(rearrange && pick))} onClick={() => onSlot?.(slot.id)}
            aria-pressed={rearrange && pick ? selected : undefined}
            aria-label={pick ? (onSlot ? (target ? 'Swap with ' : 'Select ') : '') + pick.name + ', ' + slot.position + ', rating ' + pick.rating
              : (target ? 'Place player at ' : '') + label}
            className={'pitch-token' + (pick ? ' occupied' : '') + (target ? ' highlighted' : '') + (selected ? ' chosen' : '')}>
            {pick ? <>
              <PlayerPortrait files={portraits?.[pick.playerId] ?? none} className="pitch-portrait" />
              <span className="pitch-role" aria-hidden="true">{slot.position}</span>
              <b className={'pitch-rating ' + ratingClass(pick.rating)} aria-hidden="true">{pick.rating}</b>
              <span className={'pitch-caption ' + ratingClass(pick.rating) + (captionAbove ? ' caption-above' : '')}
                aria-hidden="true" title={pick.name}>{pick.name}</span>
            </> : slot.position}
          </button>
        </div>
      })}
    </div>
    {selection && <div className="pitch-selection">
      <PlayerPortrait files={selection.portraits} />
      <div><strong className={ratingClass(selection.rating)}>{selection.name}</strong><small>{selection.positions}</small></div>
      <b className={ratingClass(selection.rating)}>{selection.rating}</b>
    </div>}
    {images.length > 0 && <div className="pitch-credits">
      {images.some(image => image.startsWith('v4/')) &&
        <a href={import.meta.env.BASE_URL + 'portraits/v4/credits.txt'} target="_blank" rel="noreferrer">Portrait credits</a>}
      {images.some(image => !image.startsWith('v4/')) &&
        <a href={import.meta.env.BASE_URL + 'portraits/archive-credits.txt'} target="_blank" rel="noreferrer">Archive credits</a>}
    </div>}
  </>
}
