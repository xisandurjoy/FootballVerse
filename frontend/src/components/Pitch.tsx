import type { Pick, Slot } from '../types'
import { ratingClass } from '../types'

export function Pitch({ slots, picks = [], highlighted = [], onSlot, rearrange = false, selectedSlot }: {
  slots: Slot[]; picks?: Pick[]; highlighted?: number[]; onSlot?: (slot: number) => void
  rearrange?: boolean; selectedSlot?: number
}) {
  return <div className={'pitch' + (onSlot ? ' pitch-interactive' : '')} role="group" aria-label="Formation pitch">
    <div className="pitch-markings" aria-hidden="true">
      <i className="halfway" /><i className="centre" /><i className="circle" />
      <i className="box box-top" /><i className="box box-bottom" /><i className="six six-top" /><i className="six six-bottom" />
    </div>
    {slots.map(slot => {
      const pick = picks.find(player => player.slot === slot.id)
      const target = highlighted.includes(slot.id)
      const selected = selectedSlot === slot.id
      return <div className="pitch-position" key={slot.id} style={{ left: slot.x + '%', top: slot.y + '%' }}>
        <button type="button" disabled={!target && !(rearrange && pick)} onClick={() => onSlot?.(slot.id)}
          aria-pressed={rearrange && pick ? selected : undefined}
          aria-label={pick ? (target ? 'Swap with ' : 'Select ') + pick.name + ', ' + slot.position + ', rating ' + pick.rating
            : 'Place player at ' + slot.position + ', slot ' + (slot.id + 1)}
          className={'pitch-token' + (pick ? ' occupied' : '') + (target ? ' highlighted' : '') + (selected ? ' chosen' : '')}>
          <span className="slot-number">{pick?.number ?? slot.position}</span>
          {pick && <span className="slot-details" aria-hidden="true">
            <span className={'slot-name ' + ratingClass(pick.rating)}>{pick.name}</span>
            <span className="slot-meta"><span>{slot.position}</span><b>{pick.rating}</b></span>
          </span>}
        </button>
        {pick && <span className={'pitch-name ' + ratingClass(pick.rating)} aria-hidden="true">{pick.name}</span>}
      </div>
    })}
  </div>
}
