// Graph client request shapes, with a mocked fetch. Run: node test/graph.test.mjs
import assert from 'node:assert/strict'
import { createGraph } from '../src/sync/graph.js'

const calls = []
const json = (status, body, headers = {}) => new Response(body === null ? null : JSON.stringify(body), { status, headers })
let throttled = false
const fetchMock = async (url, opts = {}) => {
  calls.push([opts.method || 'GET', url, opts.headers?.['If-Match']])
  if (url.endsWith('/approot/delta')) return json(200, { value: [{ id: 'a' }], '@odata.nextLink': 'https://graph.microsoft.com/v1.0/next1' })
  if (url.endsWith('/next1')) return json(200, { value: [{ id: 'b' }], '@odata.deltaLink': 'https://graph.microsoft.com/v1.0/delta?token=x' })
  if (url.includes(':/content') && !throttled) { throttled = true; return json(429, {}, { 'Retry-After': '0' }) }
  if (url.includes(':/content')) return json(201, { id: 'item1', eTag: 'e1' })
  if (url.endsWith('/items/zz')) return json(200, { id: 'zz', '@microsoft.graph.downloadUrl': 'https://dl.example/zz' })
  if (url === 'https://dl.example/zz') return json(200, { id: 'note' })
  if (url.includes('approot:/labels.json')) return json(404, { error: { code: 'itemNotFound' } })
  if (opts.method === 'DELETE') return json(404, { error: {} })
  throw new Error('unexpected ' + url)
}
const g = createGraph(async () => 'tok', fetchMock)

const d = await g.delta(null)
assert.deepEqual(d.items.map((i) => i.id), ['a', 'b'])
assert.equal(d.deltaLink, 'https://graph.microsoft.com/v1.0/delta?token=x')

const r = await g.writeJson('notes/abc.json', { id: 'abc' }, 'etag-1')
assert.deepEqual(r, { id: 'item1', eTag: 'e1' })
const put = calls.filter((c) => c[0] === 'PUT')
assert.equal(put.length, 2) // retried after 429
assert.equal(put[1][1], 'https://graph.microsoft.com/v1.0/me/drive/special/approot:/notes/abc.json:/content')
assert.equal(put[1][2], 'etag-1')

assert.deepEqual(await g.readJson({ id: 'zz' }), { id: 'note' })
assert.equal(await g.readJsonAt('labels.json'), null)
await g.remove('gone') // 404 is fine
console.log('graph client: all checks passed')
