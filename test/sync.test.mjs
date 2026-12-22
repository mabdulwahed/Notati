// Sync engine test with an in-memory OneDrive and two simulated devices. Run: node test/sync.test.mjs
import { IDBFactory } from 'fake-indexeddb'
import assert from 'node:assert/strict'
import * as db from '../src/db.js'
import { syncOnce, recordNoteDeletion, recordCollectionChange } from '../src/sync/engine.js'

// ---- fake OneDrive app folder ----
const files = new Map() // path -> { id, eTag, data }
const log = [] // { seq, id, path, deleted }
let seq = 0, ids = 0
const err = (status) => Object.assign(new Error(String(status)), { status })
const fakeGraph = {
  async delta(link) {
    const from = link ? Number(link.split(':')[1]) : 0
    const latest = new Map()
    for (const e of log) if (e.seq > from) latest.set(e.id, e)
    const items = [...latest.values()].map((e) => e.deleted ? { id: e.id, deleted: {} }
      : { id: e.id, name: e.path.split('/').pop(), eTag: files.get(e.path).eTag, file: {} })
    return { items, deltaLink: `seq:${seq}` }
  },
  async readJson(item) { return structuredClone([...files.values()].find((f) => f.id === item.id).data) },
  async readJsonAt(p) { const f = files.get(p); return f ? { item: { id: f.id, eTag: f.eTag }, data: structuredClone(f.data) } : null },
  async writeJson(p, data, eTag) {
    const f = files.get(p)
    if (eTag && f && f.eTag !== eTag) throw err(412)
    const rec = { id: f?.id || `item${++ids}`, eTag: `e${++seq}`, data: structuredClone(data) }
    files.set(p, rec); log.push({ seq, id: rec.id, path: p })
    return { id: rec.id, eTag: rec.eTag }
  },
  async uploadSmall(p, blob) { return this._store(p, blob) },
  async _store(p, blob) {
    const rec = { id: files.get(p)?.id || `item${++ids}`, eTag: `e${++seq}`, blob } // conflictBehavior=replace
    files.set(p, rec); log.push({ seq, id: rec.id, path: p })
    return { id: rec.id, eTag: rec.eTag }
  },
  sessions: new Map(),
  async createUploadSession(p) { const url = `upload://${++ids}`; this.sessions.set(url, { p, parts: [] }); return { uploadUrl: url } },
  async uploadSessionOffset(url) { const s = this.sessions.get(url); return s ? s.parts.reduce((n, b) => n + b.size, 0) : null },
  async uploadChunk(url, blob, start, end) {
    const s = this.sessions.get(url)
    if (this.failAfter !== undefined && this.failAfter-- === 0) throw err(503)
    s.parts.push(blob.slice(start, end))
    if (end < blob.size) return null
    this.sessions.delete(url)
    return this._store(s.p, new Blob(s.parts))
  },
  async thumbnail(itemId) { return new Blob(['thumb-of-' + itemId], { type: 'image/jpeg' }) },
  async download(itemId) { return [...files.values()].find((f) => f.id === itemId).blob },
  async remove(itemId) {
    for (const [p, f] of files) if (f.id === itemId) { files.delete(p); log.push({ seq: ++seq, id: itemId, path: p, deleted: true }) }
  },
}

const A = new IDBFactory(), B = new IDBFactory()
const on = (f) => db._useFactory(f)
const note = (id, title, t) => ({ id, title, body: `<p>${title}</p>`, text: title, folderId: null, color: 'default', pinned: false, archived: false,
  trashed: false, trashedAt: null, labels: [], attachments: [], createdAt: t, updatedAt: t, deviceId: 'x', _dirty: true })
const titles = async () => (await db.getAll('notes')).map((n) => n.title).sort()

// 1. Device A creates two notes and a folder, syncs.
on(A)
await db.put('notes', note('11111111-1111-1111-1111-111111111111', 'one', '2026-12-22T10:00:00Z'))
await db.put('notes', note('22222222-2222-2222-2222-222222222222', 'two', '2026-12-22T10:00:00Z'))
await db.put('folders', { id: 'f1', name: 'Work', icon: 'briefcase', parentId: null, updatedAt: '2026-12-22T10:00:00Z' })
await recordCollectionChange('folders')
await syncOnce(fakeGraph)
assert.equal(files.size, 4) // 2 notes + labels.json + folders.json
assert.ok((await db.getAll('notes')).every((n) => !n._dirty && n._remote))

// 2. Device B (with its own local note) syncs: gets A's notes and folder, uploads its own.
on(B)
await db.put('notes', note('33333333-3333-3333-3333-333333333333', 'three', '2026-12-22T10:05:00Z'))
let ch = await syncOnce(fakeGraph)
assert.deepEqual(await titles(), ['one', 'three', 'two'])
assert.equal((await db.getAll('folders'))[0].name, 'Work')
assert.ok(ch.notes && ch.folders)

// 3. A syncs again: receives 'three'. A second sync with no changes downloads nothing.
on(A)
await syncOnce(fakeGraph)
assert.deepEqual(await titles(), ['one', 'three', 'two'])
const before = seq
ch = await syncOnce(fakeGraph)
assert.equal(seq, before)
assert.ok(!ch.notes)

// 4. Conflict: both edit 'one' offline. B's edit is newer.
const edit = async (title, t) => { const n = await db.get('notes', '11111111-1111-1111-1111-111111111111'); await db.put('notes', { ...n, title, updatedAt: t, _dirty: true }) }
on(A); await edit('one-A', '2026-12-22T11:00:00Z')
on(B); await edit('one-B', '2026-12-22T11:05:00Z')
on(A); await syncOnce(fakeGraph) // A uploads first
on(B); await syncOnce(fakeGraph) // B sees conflict: its version is newer -> keeps it, saves A's as copy, uploads
assert.deepEqual(await titles(), ['one-A (نسخة متعارضة)', 'one-B', 'three', 'two'])
on(A); await syncOnce(fakeGraph)
assert.deepEqual(await titles(), ['one-A (نسخة متعارضة)', 'one-B', 'three', 'two'])

// 5. Deleting forever on A removes the note on B.
on(A)
const two = await db.get('notes', '22222222-2222-2222-2222-222222222222')
await db.remove('notes', two.id); await recordNoteDeletion([two])
await syncOnce(fakeGraph)
on(B); await syncOnce(fakeGraph)
assert.deepEqual(await titles(), ['one-A (نسخة متعارضة)', 'one-B', 'three'])

// 6. Folder deleted on B, renamed label on A: both survive the merge.
on(B)
await db.remove('folders', 'f1'); await recordCollectionChange('folders', 'f1')
await db.put('labels', { id: 'l1', name: 'urgent', color: 'red', updatedAt: '2026-12-22T12:00:00Z' }); await recordCollectionChange('labels')
await syncOnce(fakeGraph)
on(A); await syncOnce(fakeGraph)
assert.equal((await db.getAll('folders')).length, 0)
assert.equal((await db.getAll('labels'))[0].name, 'urgent')

// 7. Expired delta link (410) restarts cleanly.
on(A)
const orig = fakeGraph.delta
let first = true
fakeGraph.delta = async (link) => { if (link && first) { first = false; throw err(410) } return orig(link) }
await syncOnce(fakeGraph)
fakeGraph.delta = orig
assert.deepEqual(await titles(), ['one-A (نسخة متعارضة)', 'one-B', 'three'])

// 8. The UI keeps notes in memory without the sync markers of their latest upload. Saving such a copy
// must not look like a conflict with our own upload, and deleting it must still remove the remote file.
on(A)
const id4 = '44444444-4444-4444-4444-444444444444'
const stale = note(id4, 'four', '2026-12-22T13:00:00Z')
await db.putNote(stale)
await syncOnce(fakeGraph)
await db.putNote({ ...stale, title: 'four, edited', updatedAt: '2026-12-22T13:01:00Z' })
await syncOnce(fakeGraph)
assert.deepEqual(await titles(), ['four, edited', 'one-A (نسخة متعارضة)', 'one-B', 'three'])
assert.equal(files.get(`notes/${id4}.json`).data.title, 'four, edited')
await recordNoteDeletion([stale]); await db.remove('notes', id4)
await syncOnce(fakeGraph)
assert.ok(!files.has(`notes/${id4}.json`))
assert.deepEqual(await titles(), ['one-A (نسخة متعارضة)', 'one-B', 'three'])

// 8. Attachments: A attaches a small photo and a 7 MB video; the video waits on mobile data, then goes up in pieces.
const { ensureLocal, recordFileDeletion } = await import('../src/sync/files.js')
const NID = '44444444-4444-4444-4444-444444444444'
on(A)
const photo = new Blob(['p'.repeat(5000)], { type: 'image/jpeg' })
const video = new Blob([new Uint8Array(7 * 1024 * 1024).fill(7)], { type: 'video/mp4' })
await db.put('files', { id: 'att-photo', blob: photo, thumb: null })
await db.put('files', { id: 'att-video', blob: video, thumb: null })
const att = (id, name, type, mime, size) => ({ id, name, type, mime, size, driveItemId: '', uploaded: false, hasThumb: true })
await db.put('notes', { ...note(NID, 'trip', '2026-12-22T13:00:00Z'),
  attachments: [att('att-photo', 'a.jpg', 'image', 'image/jpeg', photo.size), att('att-video', 'v.mp4', 'video', 'video/mp4', video.size)] })
ch = await syncOnce(fakeGraph, { allowLarge: false })
assert.equal(ch.waiting, 1)
let n4 = await db.get('notes', NID)
assert.deepEqual(n4.attachments.map((a) => a.uploaded), [true, false])
assert.ok(files.has(`attachments/${NID}/a.jpg`))
fakeGraph.failAfter = 1 // connection drops after the first piece
await assert.rejects(syncOnce(fakeGraph))
delete fakeGraph.failAfter
await syncOnce(fakeGraph) // resumes the same upload session
n4 = await db.get('notes', NID)
assert.deepEqual(n4.attachments.map((a) => a.uploaded), [true, true])
assert.equal(files.get(`attachments/${NID}/v.mp4`).blob.size, video.size)
assert.ok(!n4._dirty)

// 9. B gets the note, a thumbnail on demand, and the full video only when asked.
on(B); await syncOnce(fakeGraph)
const nB = await db.get('notes', NID)
assert.equal(await db.get('files', 'att-video'), undefined)
assert.ok(await ensureLocal(fakeGraph, nB.attachments[1], 'thumb'))
assert.equal((await db.get('files', 'att-video')).blob, null)
const got = await ensureLocal(fakeGraph, nB.attachments[1], 'blob')
assert.equal(got.size, video.size)
assert.equal(got.type, 'video/mp4')

// 10. A removes the video: it leaves OneDrive and B frees its copy.
on(A)
n4 = await db.get('notes', NID)
await recordFileDeletion([n4.attachments[1]])
await db.put('notes', { ...n4, attachments: [n4.attachments[0]], updatedAt: '2026-12-22T13:10:00Z', _dirty: true })
await syncOnce(fakeGraph)
assert.ok(!files.has(`attachments/${NID}/v.mp4`))
assert.ok(files.has(`attachments/${NID}/a.jpg`))
on(B); await syncOnce(fakeGraph)
assert.equal(await db.get('files', 'att-video'), undefined)
assert.equal((await db.get('notes', NID)).attachments.length, 1)

// Changes made here while a sync is waiting for the network are kept.
{
  const during = (method, when, action) => { // runs `action` once, inside a call to the fake OneDrive
    const original = fakeGraph[method]
    fakeGraph[method] = async function (...args) {
      const result = await original.apply(this, args)
      if (when(...args)) { fakeGraph[method] = original; await action() }
      return result
    }
  }
  const C = new IDBFactory(), D = new IDBFactory()
  const id = '99999999-0000-4000-8000-000000000001'
  const T = (n) => `2026-02-01T00:00:0${n}.000Z`
  on(C); await db.put('notes', note(id, 'أصل', T(1))); await syncOnce(fakeGraph)
  on(D); await syncOnce(fakeGraph)
  assert.equal((await db.get('notes', id)).title, 'أصل')

  // Edited on D while C's newer text is on its way: both texts stay.
  on(C); await db.putNote({ ...await db.get('notes', id), title: 'من C', updatedAt: T(3), _dirty: true }); await syncOnce(fakeGraph)
  on(D)
  during('readJson', (item) => item.name === `${id}.json`, async () => db.putNote({ ...await db.get('notes', id), title: 'من D', updatedAt: T(4), _dirty: true }))
  await syncOnce(fakeGraph)
  assert.equal((await db.get('notes', id)).title, 'من D')
  assert.ok((await titles()).includes('من C (نسخة متعارضة)'), 'the text of the other device is kept as a copy')

  // A change that keeps the note's date (such as undo) while it uploads still goes up on the next sync.
  await db.putNote({ ...await db.get('notes', id), title: 'رفع', updatedAt: T(5), _dirty: true })
  during('writeJson', (p) => p === `notes/${id}.json`, async () => db.putNote({ ...await db.get('notes', id), color: 'blue', _dirty: true }))
  await syncOnce(fakeGraph)
  assert.equal((await db.get('notes', id))._dirty, true)
  await syncOnce(fakeGraph)
  assert.equal(files.get(`notes/${id}.json`).data.color, 'blue')
  assert.equal((await db.get('notes', id))._dirty, false)

  // A label renamed while the lists are merged keeps its new name, and it goes up on the next sync.
  await db.put('labels', { id: 'race', name: 'قديم', updatedAt: T(1) }); await recordCollectionChange('labels')
  during('writeJson', (p) => p === 'labels.json', async () => { await db.put('labels', { id: 'race', name: 'جديد', updatedAt: T(2) }); await recordCollectionChange('labels') })
  await syncOnce(fakeGraph)
  assert.equal((await db.get('labels', 'race')).name, 'جديد')
  await syncOnce(fakeGraph)
  assert.equal(files.get('labels.json').data.items.find((l) => l.id === 'race').name, 'جديد')

  // A note deleted forever while others are being deleted in OneDrive is not forgotten.
  const [x, y] = [2, 3].map((n) => `99999999-0000-4000-8000-00000000000${n}`)
  for (const n of [x, y]) await db.put('notes', note(n, n, T(1)))
  await syncOnce(fakeGraph)
  const forget = async (n) => { await recordNoteDeletion([await db.get('notes', n)]); await db.remove('notes', n) }
  await forget(x)
  during('remove', () => true, () => forget(y))
  await syncOnce(fakeGraph)
  await syncOnce(fakeGraph)
  assert.ok(!files.has(`notes/${x}.json`) && !files.has(`notes/${y}.json`), 'both are gone from OneDrive')

  // News is shown before uploads begin.
  on(C); await syncOnce(fakeGraph); await db.putNote({ ...await db.get('notes', id), title: 'خبر', updatedAt: T(9), _dirty: true }); await syncOnce(fakeGraph)
  on(D); await db.put('notes', note('99999999-0000-4000-8000-000000000004', 'رفع لاحق', T(1)))
  let shown = null
  await syncOnce(fakeGraph, { onPulled: async (changed) => { shown = [changed.notes, (await db.get('notes', id)).title, files.has('notes/99999999-0000-4000-8000-000000000004.json')] } })
  assert.deepEqual(shown, [true, 'خبر', false])
}

// ---- link previews ----
{
  const A = new IDBFactory(), B = new IDBFactory()
  const id = '88888888-0000-4000-8000-000000000001'
  const T = (n) => `2026-03-01T00:00:0${n}.000Z`
  const key = 'https://example.com/page'
  const linked = { ...note(id, 'رابط', T(1)), body: `<p>${key}</p>` }
  const stored = () => [...files.keys()].filter((p) => p.startsWith('links/'))
  on(A); await db.put('notes', linked); await syncOnce(fakeGraph)
  on(B); await syncOnce(fakeGraph)

  // Found on A while B edits the note: B gets it and nothing looks like a conflict.
  on(A); await db.put('previews', { key, title: 'صفحة', image: 'data:image/jpeg;base64,AA', _item: null }); await syncOnce(fakeGraph)
  assert.equal(stored().length, 1)
  on(B); await db.putNote({ ...await db.get('notes', id), title: 'معدّل', updatedAt: T(2), _dirty: true })
  const count = (await db.getAll('notes')).length
  assert.equal((await syncOnce(fakeGraph)).previews, true)
  assert.equal((await db.get('previews', key)).title, 'صفحة')
  assert.equal((await db.getAll('notes')).length, count)
  assert.equal((await syncOnce(fakeGraph)).previews, false)

  // A version without previews already read past the file.
  await db.remove('previews', key); await db.setMeta('seesPreviews', false)
  await syncOnce(fakeGraph)
  assert.ok(await db.get('previews', key))

  // It goes when the link does, on both devices, and comes back if a note still needs it.
  await db.putNote({ ...await db.get('notes', id), body: '<p></p>', updatedAt: T(3), _dirty: true }); await syncOnce(fakeGraph)
  assert.equal(stored().length, 0)
  assert.equal(await db.get('previews', key), undefined)
  on(A); await db.put('notes', { ...linked, id: '88888888-0000-4000-8000-000000000002', _dirty: true })
  await syncOnce(fakeGraph)
  assert.equal(stored().length, 1, 'another note on A still uses it')
}

console.log('sync engine: all scenarios passed')
