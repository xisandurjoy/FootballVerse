export type Competition = 'WORLD_CUP' | 'UCL'
export type Format = 'FINAL' | 'KNOCKOUT'
export type Style = 'ATTACKING' | 'DEFENSIVE' | 'BALANCED'
export type DiceAction = 'ROLL' | 'TEAM' | 'EDITION' | 'EMERGENCY'
export type Slot = { id: number; position: string; x: number; y: number }
export type Options = {
  formations: Record<string, Slot[]>
  availability: Record<Competition, Record<number, boolean>>
}
export type Guest = { code: string; token: string }
export type Pick = { playerId: string; recordId: string; name: string; number: number | null; rating: number; slot: number; position: string }
export type Portraits = Record<string, string[]>
export type TeamRatings = { overall: number | null; attack: number | null; defense: number | null }
export type Member = {
  id: string; name: string; formation: string | null; style: Style | null; ready: boolean
  host: boolean; configured: boolean; connected: boolean; pickCount: number; picks: Pick[]
  ratings: TeamRatings | null
  rearrangements: Record<string, number[]>
}
export type Card = {
  id: string; name: string | null; number: number | null; rating: number; positions: string[]; portraits: string[]
  status: 'AVAILABLE' | 'PICKED' | 'NO_OPEN_SLOT' | 'UNVERIFIED' | 'NEEDED_ELSEWHERE'
  slots: number[]
}
export type Draw = { team: string; teamCode: string; edition: string; players: Card[] }
export type Dice = {
  turn: number; activeId: string; deadline: number; skips: number; locked: boolean; picksOpen: boolean
  anotherTeam: boolean; anotherEdition: boolean; emergency: boolean; draw: Draw | null
}
export type Side = {
  id: string; name: string; goals: number; penalties: number | null
  win: boolean; scorers: { name: string; goals: number }[]
}
export type Result = {
  championId: string; championName: string
  rounds: { name: string; matches: { home: Side; away: Side }[] }[]
}
export type Room = {
  code: string; revision: number; serverTime: number; you: string; competition: Competition
  format: Format; capacity: number; seconds: number; phase: 'LOBBY' | 'DRAFT' | 'RESULTS'
  participants: Member[]; canStart: boolean; availabilityError: string | null
  dice: Dice | null; result: Result | null; rematchCode: string | null
  yourPortraits?: Portraits
}
export const competition = {
  WORLD_CUP: { name: 'Nation', subtitle: 'FIFA World Cup', team: 'Nation', edition: 'World Cup' },
  UCL: { name: 'Club', subtitle: 'European Cup / UEFA Champions League', team: 'Club', edition: 'Season' },
}
export const styleLabel = { ATTACKING: 'Attacking', DEFENSIVE: 'Defensive', BALANCED: 'Balanced' }
const ratingThresholds = { gold: 90, green: 85, standard: 75 }
export function ratingClass(rating: number) {
  if (rating >= ratingThresholds.gold) return 'rating-gold'
  if (rating >= ratingThresholds.green) return 'rating-green'
  return rating >= ratingThresholds.standard ? 'rating-standard' : 'rating-muted'
}
