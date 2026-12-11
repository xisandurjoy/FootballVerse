import type { Pick, Slot } from '../types'
import { ratingClass } from '../types'

export const sampleSlots: Slot[] = [
  { id: 0, position: 'LW', x: 19, y: 21 }, { id: 1, position: 'ST', x: 50, y: 15 }, { id: 2, position: 'RW', x: 81, y: 21 },
  { id: 3, position: 'CM', x: 24, y: 46 }, { id: 4, position: 'DM', x: 50, y: 54 }, { id: 5, position: 'CM', x: 76, y: 46 },
  { id: 6, position: 'LB', x: 13, y: 71 }, { id: 7, position: 'CB', x: 38, y: 74 }, { id: 8, position: 'CB', x: 62, y: 74 },
  { id: 9, position: 'RB', x: 87, y: 71 }, { id: 10, position: 'GK', x: 50, y: 89 },
]
const heroNames: Record<number, { number: number; name: string }> = {
  0: { number: 7, name: 'LW' }, 1: { number: 9, name: 'ST' }, 2: { number: 11, name: 'RW' },
  4: { number: 6, name: 'DM' }, 10: { number: 1, name: 'GK' },
}

export function Pitch({ slots, picks = [], highlighted = [], onSlot, preview = false, rearrange = false, selectedSlot }: {
  slots: Slot[]; picks?: Pick[]; highlighted?: number[]; onSlot?: (slot: number) => void; preview?: boolean
  rearrange?: boolean; selectedSlot?: number
}) {
  return <div className={'pitch' + (preview ? ' pitch-preview' : '')} aria-label={preview ? 'Example 4-3-3 football pitch' : 'Formation pitch'}>
    <div className="pitch-markings" aria-hidden="true">
      <i className="halfway" /><i className="centre" /><i className="circle" />
      <i className="box box-top" /><i className="box box-bottom" /><i className="six six-top" /><i className="six six-bottom" />
    </div>
    {slots.map(slot => {
      const pick = picks.find(player => player.slot === slot.id)
      const example = preview ? heroNames[slot.id] : undefined
      const target = highlighted.includes(slot.id)
      const selected = selectedSlot === slot.id
      const title = pick ? pick.name : example?.name
      return <div className="pitch-position" key={slot.id} style={{ left: slot.x + '%', top: slot.y + '%' }}>
        <button type="button" disabled={!target && !(rearrange && pick)} onClick={() => onSlot?.(slot.id)}
          aria-pressed={rearrange && pick ? selected : undefined}
          aria-label={pick ? (target ? 'Swap with ' : 'Select ') + pick.name + ', ' + slot.position
            : 'Place player at ' + slot.position + ', slot ' + (slot.id + 1)}
          className={'pitch-token' + (pick || example ? ' occupied' : '') + (target ? ' highlighted' : '')
            + (selected ? ' chosen' : '') + (preview && slot.id === 1 ? ' illustrated' : '')}>
          {pick?.number ?? example?.number ?? slot.position}
        </button>
        {title && <span className={'pitch-name ' + (pick ? ratingClass(pick.rating) : '')}>{title}</span>}
      </div>
    })}
  </div>
}
