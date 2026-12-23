// Clearing the cache keeps everything that OneDrive does not have. Run: node test/cache.test.mjs
import assert from 'node:assert/strict'
import { IDBFactory } from 'fake-indexeddb'
globalThis.localStorage = { getItem: () => null, setItem() {} }
globalThis.document = { addEventListener() {} } // the app's plugins look for a page
const db = await import('../src/db.js')
const { cacheUse, clearCache } = await import('../src/attachments.js')
const { graph } = await import('../src/sync/remote.js')

db._useFactory(new IDBFactory())
const blob = (n) => new Blob(['x'.repeat(n)])
const att = (id, uploaded = true) => ({ id, type: 'image', name: id, mime: 'image/png', size: 100, uploaded, driveItemId: uploaded ? `d-${id}` : '' })
await db.put('notes', { ...db.newNote({ title: 'n' }), attachments: [att('copy'), att('added'), att('waiting', false), att('gone'), att('changed')] })
await db.put('files', { id: 'copy', blob: blob(100), thumb: blob(5), preview: blob(7) })
await db.put('files', { id: 'added', blob: new File(['x'.repeat(100)], 'a'), thumb: blob(5), preview: null })
await db.put('files', { id: 'waiting', blob: blob(100), thumb: blob(5) })
await db.put('files', { id: 'gone', blob: blob(100), thumb: blob(5) })
await db.put('files', { id: 'changed', blob: blob(100), thumb: blob(5) })
const kept = async (id) => { const f = await db.get('files', id); return [!!f.blob, !!f.thumb, !!f.preview] }

assert.equal(await cacheUse(false), 0) // signed out, nothing could be fetched again
assert.equal(await cacheUse(true), 112 + 105 + 105)

graph.item = async () => { throw Object.assign(new Error('offline'), { status: 0 }) }
await assert.rejects(clearCache(true))
assert.deepEqual(await kept('copy'), [true, true, true])

graph.item = async (id) => {
  if (id === 'd-gone') throw Object.assign(new Error('gone'), { status: 404 })
  return { size: id === 'd-changed' ? 99 : 100 }
}
await clearCache(true)
assert.deepEqual(await kept('copy'), [false, false, false])
for (const id of ['added', 'waiting', 'gone', 'changed']) assert.deepEqual((await kept(id)).slice(0, 2), [true, true], id)
console.log('cache: all checks passed')
