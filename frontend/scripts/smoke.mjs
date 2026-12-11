import assert from 'node:assert/strict'
import { setTimeout as delay } from 'node:timers/promises'
import { Client } from '@stomp/stompjs'

const base = new URL(process.env.FOOTBALLVERSE_URL ?? 'http://127.0.0.1:8080')
const ws = new URL('/ws', base)
ws.protocol = base.protocol === 'https:' ? 'wss:' : 'ws:'

async function request(path, { token, method = 'GET', body, status = 200 } = {}) {
  const response = await fetch(new URL('/api/rooms' + path, base), {
    method,
    headers: {
      ...(token && { Authorization: 'Bearer ' + token }),
      ...(body && { 'Content-Type': 'application/json' }),
    },
    body: body ? JSON.stringify(body) : undefined,
    signal: AbortSignal.timeout(5000),
  })
  const data = response.status === 204 ? null : await response.json()
  assert.equal(response.status, status, data?.message ?? path)
  return data
}
const view = ({ code, token }) => request('/' + code, { token })
const action = ({ code, token }, path, state, body = {}, method = 'POST', status = 204) => {
  const snapshot = status === 204 && (path === 'dice' || path === 'pick')
  return request('/' + code + '/' + path + (snapshot ? '?snapshot=true' : ''), {
    token, method, body: { ...body, revision: state.revision }, status: snapshot ? 200 : status,
  })
}

async function waitFor(predicate) {
  for (let i = 0; i < 80; i++) {
    if (await predicate()) return
    await delay(50)
  }
  throw new Error('Timed out waiting for the room update')
}

function subscribe({ code, token }) {
  let changes = 0
  const client = new Client({
    brokerURL: ws.toString(), reconnectDelay: 0, connectionTimeout: 4000,
    onConnect: () => client.subscribe('/topic/rooms/' + code, () => changes++, { Authorization: 'Bearer ' + token }),
  })
  client.activate()
  return { client, changes: () => changes }
}

async function smoke(competition, capacity) {
  const host = await request('', {
    method: 'POST', status: 201,
    body: { competition, format: capacity === 2 ? 'FINAL' : 'KNOCKOUT', capacity, seconds: 20 },
  })
  const guests = [host]
  for (let i = 1; i < capacity; i++) guests.push(await request('/' + host.code + '/join', { method: 'POST' }))
  let hostSocket = subscribe(host)
  const awaySocket = subscribe(guests[1])
  try {
    await waitFor(async () => (await view(host)).participants.slice(0, 2).every(p => p.connected))
    const eventCount = hostSocket.changes()
    for (const [index, guest] of guests.entries()) {
      const state = await view(guest)
      const formation = capacity === 2
        ? (competition === 'WORLD_CUP' ? '4-4-1-1' : '3-5-2 (Wing-backs)')
        : state.participants.find(p => p.id === state.you).formation
      await action(guest, 'settings', state, { name: 'Smoke team ' + (index + 1), formation, style: 'BALANCED' }, 'PUT')
      await action(guest, 'ready', await view(guest), { ready: true }, 'PUT')
    }
    await waitFor(() => hostSocket.changes() > eventCount)
    assert.equal((await view(host)).canStart, true)
    await action(guests[1], 'start', await view(guests[1]), {}, 'POST', 403)
    await action(host, 'start', await view(host))
    const before = await view(host)
    await hostSocket.client.deactivate()
    await waitFor(async () => !(await view(host)).participants[0].connected)
    hostSocket = subscribe(host)
    await waitFor(async () => (await view(host)).participants[0].connected)
    assert.equal((await view(host)).dice.deadline, before.dice.deadline)

    let immediatePicks = 0
    let fixtureSkipChecked = false
    for (let turn = 0; turn < capacity * 11; turn++) {
      const guest = guests[turn % capacity]
      let state = await view(guest)
      assert.equal(state.dice.turn, turn)
      assert.equal(state.dice.activeId, state.you)
      state = await action(guest, 'dice', state, { action: 'ROLL' })
      assert.ok(state.dice.picksOpen, 'Rolling returns a pick-enabled snapshot')
      if (!fixtureSkipChecked && !state.dice.locked) {
        const skip = state.dice.anotherTeam ? 'TEAM' : state.dice.anotherEdition ? 'EDITION' : null
        if (skip) {
          const deadline = state.dice.deadline
          state = await action(guest, 'dice', state, { action: skip })
          assert.ok(state.dice.picksOpen, 'Skipping returns a pick-enabled snapshot')
          assert.equal(state.dice.skips, 2)
          assert.equal(state.dice.deadline, deadline)
          fixtureSkipChecked = true
        }
      }
      if (state.dice.emergency) {
        state = await action(guest, 'dice', state, { action: 'EMERGENCY' })
      }
      const card = state.dice.draw.players.find(player => player.slots.length > 0)
      assert.ok(card, 'A verified player is selectable')
      if (!state.dice.locked && state.serverTime < state.dice.deadline) immediatePicks++
      const committed = await action(guest, 'pick', state, { recordId: card.id, slot: card.slots[0] })
      const participant = committed.participants.find(p => p.id === state.you)
      assert.equal(participant.picks.at(-1).recordId, card.id)
      if (committed.dice) {
        assert.equal(committed.dice.turn, turn + 1)
        assert.equal(committed.dice.skips, 0)
        assert.equal(committed.dice.picksOpen, false)
        assert.equal((await view(guests[(turn + 1) % capacity])).dice.skips, 3)
      }
    }
    const final = await view(host)
    assert.equal(final.phase, 'RESULTS')
    const ownTeams = (await Promise.all(guests.map(view))).map(state =>
      state.participants.find(participant => participant.id === state.you))
    const picks = ownTeams.flatMap(p => p.picks)
    assert.equal(new Set(picks.map(p => p.playerId)).size, capacity * 11)
    if (capacity === 2) {
      const exactRoles = competition === 'WORLD_CUP' ? ['CF'] : ['LWB', 'RWB']
      for (const participant of ownTeams) {
        assert.ok(exactRoles.every(role => participant.picks.some(pick => pick.position === role)))
      }
    }
    assert.equal(final.result.rounds.flatMap(round => round.matches).length, capacity - 1)
    assert.deepEqual((await view(guests[1])).result, final.result)
    assert.ok(immediatePicks > 0, 'The draft must accept picks while normal skips are open')
    assert.ok(fixtureSkipChecked, 'The competition must offer a normal skip during the draft')
    console.log(competition + ' ' + capacity + '-seat draft: ' + picks.length + ' unique picks, ' + immediatePicks + ' before the deadline, bracket verified.')
    if (capacity <= 4) await checkCompletedRoomActions(guests, final)
  } finally {
    await Promise.all([hostSocket.client.deactivate(), awaySocket.client.deactivate()])
  }
}

async function checkCompletedRoomActions([host, other], original) {
  const post = (guest, path, status = 200) =>
    request('/' + guest.code + '/' + path, { token: guest.token, method: 'POST', status })
  await post(other, 'rematch', 403)
  const rematch = await post(host, 'rematch')
  assert.equal(rematch.token, host.token)
  assert.notEqual(rematch.code, host.code)
  const oldView = await view(other)
  assert.deepEqual(oldView.result, original.result)
  assert.equal(oldView.rematchCode, rematch.code)
  assert.equal((await view(rematch)).participants.length, 1)
  const joined = await post(other, 'rematch')
  assert.deepEqual(joined, { code: rematch.code, token: other.token })
  const lobby = await view(joined)
  assert.equal(lobby.you, oldView.you)
  assert.equal(lobby.phase, 'LOBBY')
  assert.equal(lobby.capacity, original.capacity)
  assert.equal(lobby.format, original.format)
  assert.equal(lobby.competition, original.competition)
  assert.equal(lobby.seconds, original.seconds)
  assert.equal(lobby.dice, null)
  assert.equal(lobby.result, null)
  assert.ok(lobby.participants.every(member => !member.ready && member.picks.length === 0))
  await post(host, 'leave', 204)
  await request('/' + host.code, { token: host.token, status: 403 })
  assert.deepEqual((await view(other)).result, original.result)
  await post(other, 'leave', 204)
  await request('/' + other.code, { token: other.token, status: 403 })
  assert.equal((await view(rematch)).participants.length, 2)
  console.log(original.format + ' result actions: opt-in rematch and independent departures verified.')
}

for (const competition of ['WORLD_CUP', 'UCL']) {
  for (const capacity of [2, 4, 8, 16]) await smoke(competition, capacity)
}
