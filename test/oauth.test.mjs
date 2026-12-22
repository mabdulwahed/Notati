// Android sign-in flow with a mocked token endpoint. Run: node test/oauth.test.mjs
import assert from 'node:assert/strict'
import { createHash } from 'node:crypto'
import { createOAuth } from '../src/sync/oauth.js'

const redirectUri = 'msalclient://auth'
const idToken = (claims) => `x.${Buffer.from(JSON.stringify(claims)).toString('base64url')}.x`
const data = new Map()
const storage = { getItem: (k) => data.get(k) ?? null, setItem: (k, v) => data.set(k, v), removeItem: (k) => data.delete(k) }
let opened, time = 0, reply
const posts = []
const auth = createOAuth({
  clientId: 'client', scopes: ['User.Read', 'offline_access'], redirectUri, storage, now: () => time,
  openUrl: async (url) => { opened = new URL(url) },
  post: async (url, form) => { posts.push(form); return reply(form) },
})
const ok = (n) => () => ({ status: 200, data: { access_token: `at${n}`, refresh_token: `rt${n}`, expires_in: 3600, id_token: idToken({ name: 'محمد', preferred_username: 'm@example.com' }) } })

// Signed out.
assert.equal(await auth.getAccount(), null)
await assert.rejects(auth.getToken(), /signed-out/)

// Links that don't belong to a sign-in started here are ignored.
assert.equal(await auth.handleRedirect(`${redirectUri}?code=evil&state=guess`), false)
await auth.signIn()
assert.equal(await auth.handleRedirect(`${redirectUri}?code=evil&state=guess`), false)
assert.equal(posts.length, 0)

// Sign in: the code is redeemed with the verifier matching the challenge, and the link works once.
const q = opened.searchParams
assert.equal(q.get('redirect_uri'), redirectUri)
assert.equal(q.get('scope'), 'openid profile User.Read offline_access')
reply = ok(1)
const link = `${redirectUri}?code=c1&state=${q.get('state')}`
assert.equal(await auth.handleRedirect(link), true)
assert.equal(posts[0].code, 'c1')
assert.equal(createHash('sha256').update(posts[0].code_verifier).digest('base64url'), q.get('code_challenge'))
assert.equal(await auth.handleRedirect(link), false)
assert.deepEqual(await auth.getAccount(), { name: 'محمد', username: 'm@example.com' })
assert.equal(await auth.getToken(), 'at1')
assert.equal(posts.length, 1)

// Expired: simultaneous callers share one refresh, and the new refresh token is kept.
time = 3600_000
reply = ok(2)
assert.deepEqual(await Promise.all([auth.getToken(), auth.getToken()]), ['at2', 'at2'])
assert.equal(posts.length, 2)
assert.equal(posts[1].refresh_token, 'rt1')

// A temporary failure keeps the session; a revoked one signs out.
time = 7200_000
reply = () => { throw new Error('offline') }
await assert.rejects(auth.getToken(), /offline/)
assert.ok(await auth.getAccount())
reply = () => ({ status: 400, data: { error: 'invalid_grant', error_description: 'expired' } })
await assert.rejects(auth.getToken(), /signed-out/)
assert.equal(await auth.getAccount(), null)

// Cancelling is not an error; other failures are reported.
await auth.signIn()
assert.equal(await auth.handleRedirect(`${redirectUri}?error=access_denied&state=${opened.searchParams.get('state')}`), false)
await auth.signIn()
await assert.rejects(auth.handleRedirect(`${redirectUri}?error=server_error&error_description=Oops&state=${opened.searchParams.get('state')}`), /Oops/)

// Signing out during a refresh stays signed out.
await auth.signIn()
reply = ok(3)
await auth.handleRedirect(`${redirectUri}?code=c3&state=${opened.searchParams.get('state')}`)
time = 99_999_999
reply = async () => { await auth.signOut(); return ok(4)() }
await assert.rejects(auth.getToken(), /signed-out/)
assert.equal(await auth.getAccount(), null)

console.log('oauth: all scenarios passed')
