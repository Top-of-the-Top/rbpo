import assert from 'node:assert/strict'
import { randomBytes } from 'node:crypto'
import { setTimeout as sleep } from 'node:timers/promises'
import test from 'node:test'
import { createApi, transitionInput } from '../src/api.ts'

const origin = 'https://localhost:5173'
const mailbox = 'http://127.0.0.1:8025/api/v1/'

function send(path, options = {}) {
  const headers = new Headers(options.headers)
  headers.set('Origin', origin)
  return fetch(origin + path, { ...options, headers, signal: options.signal ?? AbortSignal.timeout(8000) })
}

async function start(operation, body, expected) {
  const response = await send('/api/auth/' + operation, {
    method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body),
  })
  assert.equal(response.status, expected, operation)
  return response.json()
}

async function mailCode(email) {
  const deadline = Date.now() + 20000
  while (Date.now() < deadline) {
    const response = await fetch(mailbox + 'messages?limit=100', { signal: AbortSignal.timeout(3000) })
    assert.equal(response.status, 200)
    const { messages } = await response.json()
    const letter = messages.find(message => message.To.some(address => address.Address === email))
    if (letter) {
      const details = await fetch(mailbox + 'message/' + letter.ID, { signal: AbortSignal.timeout(3000) })
      assert.equal(details.status, 200)
      const code = /\b\d{6}\b/.exec((await details.json()).Text)?.[0]
      if (code) return code
    }
    await sleep(250)
  }
  assert.fail('Mailpit did not receive the confirmation code')
}

async function register(role) {
  const username = 'ek3-' + role + '-' + randomBytes(5).toString('hex')
  const email = username + '@example.org'
  const { challengeId, accessToken } = await start('register', {
    username, email, displayName: role, password: randomBytes(16).toString('hex'),
  }, 202)
  assert.equal(accessToken, undefined)
  const tokens = await start('verify', { challengeId, code: await mailCode(email) }, 200)
  return { username, api: createApi(tokens, () => {}, send) }
}

async function seeEvent(reader, kind) {
  let buffer = ''
  while (true) {
    const { done, value } = await reader.read()
    assert.equal(done, false, 'The stream closed before ' + kind)
    buffer += value
    const frames = buffer.split(/\r?\n\r?\n/)
    buffer = frames.pop() ?? ''
    if (frames.some(frame => frame.split(/\r?\n/).some(line =>
      line.startsWith('event:') && line.slice(6).trim() === kind))) return
  }
}

test('live HTTPS SR-01 / SR-02 / SR-03 / SR-09 / SR-17 / SR-18 through the frontend proxy', { timeout: 85000 }, async () => {
  const owner = await register('author')
  const executor = await register('executor')
  const outside = await register('outside')
  const team = await owner.api.write('/api/teams', 'POST', { name: 'Проверка EK3' })
  const base = '/api/teams/' + team.id
  await assert.rejects(outside.api.get(base + '/board'), { status: 404 })
  const assignee = await owner.api.write(base + '/members', 'POST', { username: executor.username })
  const stream = await executor.api.response(base + '/events', {
    headers: { Accept: 'text/event-stream' }, signal: AbortSignal.timeout(12000),
  })
  const reader = stream.body.pipeThrough(new TextDecoderStream()).getReader()
  try {
    await seeEvent(reader, 'ready')
    const created = await owner.api.write(base + '/tasks', 'POST', {
      title: 'Проверка жизненного цикла', description: 'Синтетическая задача', assigneeId: assignee.id,
    })
    await seeEvent(reader, 'changed')
    const path = base + '/tasks/' + created.id
    const move = (actor, card, status, reason = '') => actor.api.write(path + '/transitions', 'POST',
      transitionInput(card.status, status, card.version, reason))
    await assert.rejects(outside.api.get(path), { status: 404 })
    await assert.rejects(owner.api.response(path + '/transitions', {
      method: 'POST', headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ toStatus: 'IN_PROGRESS', expectedVersion: created.version }),
    }), { status: 403 })
    const doing = await move(executor, created, 'IN_PROGRESS')
    const review = await move(executor, doing, 'IN_REVIEW')
    await assert.rejects(move(executor, review, 'DONE'), { status: 403 })
    await assert.rejects(owner.api.write(path + '/transitions', 'POST',
      { toStatus: 'IN_PROGRESS', expectedVersion: review.version }), { status: 400, code: 'REASON_REQUIRED' })
    const rework = await move(owner, review, 'IN_PROGRESS', 'Уточнить результат')
    assert.equal(rework.status, 'IN_PROGRESS')
    const details = await owner.api.get(path)
    assert.equal(details.history.nodes[0].reason, 'Уточнить результат')
    const secondReview = await move(executor, rework, 'IN_REVIEW')
    await assert.rejects(move(owner, review, 'DONE'), { status: 409, code: 'STALE_VERSION' })
    const finished = await move(owner, secondReview, 'DONE')
    assert.equal(finished.status, 'DONE')
    await owner.api.write(base + '/members/' + assignee.id, 'DELETE')
    await assert.rejects(executor.api.get(base + '/board'), { status: 404 })
    await assert.rejects(executor.api.get(path), { status: 404 })
  } finally {
    await reader.cancel().catch(() => undefined)
  }
})
