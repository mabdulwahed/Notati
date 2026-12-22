// Note history and backups. Run: node test/backup.test.mjs
import { IDBFactory } from 'fake-indexeddb'
import assert from 'node:assert/strict'
import * as db from '../src/db.js'
import { createBackup, restoreBackup, NotABackup } from '../src/backup.js'
import { ZipWriter, readZip } from '../src/zip.js'

const at = (min) => new Date(Date.parse('2026-01-01T10:00:00Z') + min * 60_000).toISOString()
const note = (id, title, text, min, extra = {}) => ({ id, title, body: `<p>${text}</p>`, text, folderId: null, color: 'default', pinned: false,
  archived: false, trashed: false, trashedAt: null, labels: [], attachments: [], createdAt: at(0), updatedAt: at(min), deviceId: 'x', ...extra })
const texts = async (id) => (await db.getVersions(id)).map((v) => v.text)

// ---- History ----
db._useFactory(new IDBFactory())
const long = 'x'.repeat(200)
await db.putNote(note('a', 'A', 'first', 0))
assert.deepEqual(await texts('a'), [], 'a new note has no history')
await db.putNote(note('a', 'A', 'first, more', 0.1))
await db.putNote(note('a', 'A', 'first, more and more', 0.2))
assert.deepEqual(await texts('a'), ['first'], 'saves while typing are not all kept')
await db.putNote({ ...note('a', 'A', 'first, more and more', 30), color: 'blue' })
assert.equal((await texts('a')).length, 1, 'a new colour is not a new text')
await db.putNote(note('a', 'A', long, 60))
assert.deepEqual(await texts('a'), ['first, more and more', 'first'], 'the text before a new round of edits is kept')
await db.putNote(note('a', '', '', 60.1))
assert.equal((await texts('a'))[0], long, 'text wiped seconds after it was written is kept')
await db.putNote(note('a', 'A', 'again', 90))
assert.equal((await texts('a')).length, 3, 'empty and repeated texts are not kept')
for (let i = 0; i < 70; i++) await db.putNote(note('a', 'A', `edit ${i}`, 100 + i * 5))
assert.equal((await texts('a')).length, db.MAX_VERSIONS)
assert.equal((await texts('a'))[0], 'edit 68')
await db.keepVersion(note('b', 'B', 'other', 0))
await db.removeVersions(['a'])
assert.deepEqual([await texts('a'), await texts('b')], [[], ['other']])

// ---- Backup and restore ----
const bytes = new Uint8Array(5_000_000).map((_, i) => i % 251)
const att = (id, name, extra = {}) => ({ id, name, type: 'file', mime: 'application/pdf', size: 1, uploaded: false, driveItemId: '', hasThumb: false, ...extra })
db._useFactory(new IDBFactory())
await db.put('folders', { id: 'f1', name: 'العمل', parentId: null, updatedAt: at(0) })
await db.put('labels', { id: 'l1', name: 'مهم', updatedAt: at(0) })
await db.put('files', { id: 'here', blob: new Blob([bytes]), thumb: null })
await db.put('notes', note('n1', 'عرض سعر', 'نص', 1, { folderId: 'f1', labels: ['l1'], _dirty: false, _remote: { itemId: 'i', eTag: 'e' },
  attachments: [att('here', 'عرض: سعر/1.pdf', { uploaded: true, driveItemId: 'old' }), att('cloud', 'c.pdf', { uploaded: true, driveItemId: 'c' }), att('lost', 'l.pdf')] }))
await db.put('notes', note('n2', 'Two', 'old text', 1))
await db.put('notes', note('n3', 'Three', 'same', 1))
const made = await createBackup({ download: async (a) => (a.id === 'cloud' ? new Blob(['from onedrive']) : null) })
assert.deepEqual([made.notes, made.files, made.missing], [3, 2, 1])

// On an empty device everything returns, ready to upload.
db._useFactory(new IDBFactory())
assert.deepEqual(await restoreBackup(made.blob), { added: 3, inHistory: 0, same: 0, missing: 1 })
const n1 = await db.get('notes', 'n1')
assert.deepEqual([n1.title, n1.folderId, n1._dirty, n1._remote], ['عرض سعر', 'f1', true, null])
assert.deepEqual(n1.attachments.map((a) => a.uploaded), [false, false, false])
assert.deepEqual(new Uint8Array(await (await db.get('files', 'here')).blob.arrayBuffer()), bytes)
assert.equal(await (await db.get('files', 'cloud')).blob.text(), 'from onedrive')
assert.equal((await db.getAll('folders'))[0].name, 'العمل')
assert.ok(await db.getMeta('foldersDirty'))

// Restoring over edited notes never replaces them.
await db.put('notes', note('n2', 'Two', 'new text', 50))
await db.remove('notes', 'n1')
await db.remove('labels', 'l1')
assert.deepEqual(await restoreBackup(made.blob), { added: 1, inHistory: 1, same: 1, missing: 1 })
assert.equal((await db.get('notes', 'n2')).text, 'new text')
assert.deepEqual(await texts('n2'), ['old text'])
assert.equal((await db.getAll('labels')).length, 1)
assert.deepEqual(await restoreBackup(made.blob), { added: 0, inHistory: 0, same: 3, missing: 0 }, 'a second time changes nothing')

// Files that are not backups.
const other = new ZipWriter()
await other.add('hello.txt', new Blob(['hi']))
for (const bad of [new Blob(['not a zip']), new Blob([]), other.finish(), made.blob.slice(0, made.blob.size - 100)]) {
  await assert.rejects(restoreBackup(bad), NotABackup)
}
assert.equal(await (await (await readZip(other.finish())).get('hello.txt')()).text(), 'hi')

if (process.argv[2]) (await import('node:fs')).writeFileSync(process.argv[2], Buffer.from(await made.blob.arrayBuffer()))
console.log('history and backup: all scenarios passed')
