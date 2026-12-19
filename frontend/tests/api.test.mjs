import assert from 'node:assert/strict'
import test from 'node:test'
import { auth, createApi, resendCode, transitionInput } from '../src/api.ts'

const tokens = { accessToken: 'test-access', refreshToken: 'test-refresh' }
const json = (body, status = 200) => Response.json(body, { status })

test('SR-10 resending requests a replacement using only the current challenge', async t => {
  const replacement = { challengeId: 'new', expiresAt: '2026-12-19T10:00:00Z' }
  t.mock.method(globalThis, 'fetch', async (path, init) => {
    assert.equal(path, '/api/auth/resend')
    assert.equal(init.method, 'POST')
    assert.deepEqual(JSON.parse(init.body), { challengeId: 'current' })
    return json(replacement, 202)
  })
  assert.deepEqual(await resendCode('current'), replacement)
})

test('SR-10 only INVALID_CODE on resend means the challenge must be restarted', async t => {
  t.mock.method(globalThis, 'fetch', async () => json({ code: 'INVALID_CODE' }, 400))
  assert.equal(await resendCode('inactive'), null)
  await assert.rejects(auth('verify', { challengeId: 'active', code: '000000' }), { code: 'INVALID_CODE' })
})

test('SR-14 a rate limit on resend does not invalidate the current challenge', async t => {
  t.mock.method(globalThis, 'fetch', async () => json({ code: 'RATE_LIMITED' }, 429))
  await assert.rejects(resendCode('active'), { status: 429, code: 'RATE_LIMITED' })
})

test('SR-11 sends bearer and refreshes once across simultaneous requests', async () => {
  let refreshes = 0
  const api = createApi(tokens, () => assert.fail('Unexpected session expiry'), async (path, init) => {
    if (path === '/api/auth/refresh') {
      refreshes++
      assert.deepEqual(JSON.parse(init.body), { refreshToken: 'test-refresh' })
      return json({ accessToken: 'new-access', refreshToken: 'new-refresh' })
    }
    return init.headers.get('Authorization') === 'Bearer new-access' ? json({ path }) : json({}, 401)
  })
  assert.deepEqual(await Promise.all([api.get('/api/user'), api.get('/api/teams')]),
    [{ path: '/api/user' }, { path: '/api/teams' }])
  assert.equal(refreshes, 1)
})

test('SR-11 rejects an invalid session without retrying the protected operation', async () => {
  const paths = []
  let expired = 0
  const api = createApi(tokens, () => expired++, async (path) => {
    paths.push(path)
    return json({}, 401)
  })
  await assert.rejects(api.get('/api/teams'), { status: 401 })
  assert.deepEqual(paths, ['/api/teams', '/api/auth/refresh'])
  assert.equal(expired, 1)
})

test('SR-09 sends the version and the mandatory rework reason', () => {
  assert.deepEqual(transitionInput('IN_REVIEW', 'IN_PROGRESS', 7, '  Уточнить срок  '), {
    toStatus: 'IN_PROGRESS', expectedVersion: 7, reason: 'Уточнить срок',
  })
  assert.throws(() => transitionInput('IN_REVIEW', 'IN_PROGRESS', 7, '  '))
  assert.deepEqual(transitionInput('TODO', 'IN_PROGRESS', 2, ''), {
    toStatus: 'IN_PROGRESS', expectedVersion: 2,
  })
})

test('SR-15 never sends the bearer to absolute URLs or follows redirects', async () => {
  let calls = 0
  const api = createApi(tokens, () => {}, async (path, init) => {
    calls++
    assert.equal(path, '/api/user')
    assert.equal(init.redirect, 'error')
    assert.equal(init.headers.get('Authorization'), 'Bearer test-access')
    return json({})
  })
  await assert.rejects(api.get('https://example.test/api/user'))
  assert.equal(calls, 0)
  await api.get('/api/user')
  assert.equal(calls, 1)
})
