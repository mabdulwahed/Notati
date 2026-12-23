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
  if (url.endsWith(':/createUploadSession')) return json(200, { uploadUrl: 'https://up.example/s1' })
  if (url === 'https://up.example/s1' && (opts.method || 'GET') === 'GET') return json(200, { nextExpectedRanges: ['5-'] })
  if (url === 'https://up.example/gone') return json(404, {})
  if (url === 'https://up.example/s1') return opts.headers['Content-Range'].endsWith('-9/10') ? json(201, { id: 'big1' }) : json(202, { nextExpectedRanges: ['5-'] })
  if (url.endsWith('/items/v1/thumbnails?select=medium')) return json(200, { value: [{ medium: { url: 'https://th.example/v1' } }] })
  if (url.endsWith('/items/v1/thumbnails?select=c1600x1600,large')) return json(200, { value: [{ large: { url: 'https://th.example/v1-large' } }] })
  if (url === 'https://th.example/v1-large') return new Response(new Blob(['large jpg']), { status: 200 })
  if (url === 'https://th.example/v1') return new Response(new Blob(['jpg']), { status: 200 })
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
// Attachments
calls.length = 0
await g.uploadSmall('attachments/n1/صورة.jpg', new Blob(['x'], { type: 'image/jpeg' }))
assert.equal(calls[0][1], 'https://graph.microsoft.com/v1.0/me/drive/special/approot:/attachments/n1/' + encodeURIComponent('صورة.jpg') + ':/content?@microsoft.graph.conflictBehavior=replace')
const s = await g.createUploadSession('attachments/n1/v.mp4')
assert.equal(s.uploadUrl, 'https://up.example/s1')
assert.equal(await g.uploadSessionOffset('https://up.example/s1'), 5)
assert.equal(await g.uploadSessionOffset('https://up.example/gone'), null)
const big = new Blob(['0123456789'])
const seen = []
const g2 = createGraph(async () => 'tok', async (url, opts) => { seen.push(opts.headers); return fetchMock(url, opts) })
assert.equal(await g2.uploadChunk('https://up.example/s1', big, 0, 5), null)
assert.deepEqual(await g2.uploadChunk('https://up.example/s1', big, 5, 10), { id: 'big1' })
assert.equal(seen[0]['Content-Range'], 'bytes 0-4/10')
assert.equal(seen[1]['Content-Range'], 'bytes 5-9/10')
assert.ok(!seen[0].Authorization) // upload URLs are pre-authenticated
assert.equal(await (await g.thumbnail('v1')).text(), 'jpg')
assert.equal(await (await g.thumbnail('v1', true)).text(), 'large jpg') // where there is no larger size
console.log('graph client: all checks passed')
