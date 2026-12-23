// Local storage layer on IndexedDB. The same records are synced to OneDrive.

import { SPACE } from './space.js'
const DB_NAME = SPACE
const DB_VERSION = 5

let dbPromise
let factory // tests can point the app at a separate in-memory database

export function _useFactory(f) {
  factory = f
  dbPromise = undefined
}

function openDb() {
  if (!dbPromise) {
    dbPromise = new Promise((resolve, reject) => {
      const req = (factory || indexedDB).open(DB_NAME, DB_VERSION)
      req.onupgradeneeded = () => {
        const db = req.result
        if (!db.objectStoreNames.contains('notes')) db.createObjectStore('notes', { keyPath: 'id' })
        if (!db.objectStoreNames.contains('labels')) db.createObjectStore('labels', { keyPath: 'id' })
        if (!db.objectStoreNames.contains('folders')) db.createObjectStore('folders', { keyPath: 'id' })
        // Attachment bytes that are on this device: { id, blob, thumb }.
        if (!db.objectStoreNames.contains('files')) db.createObjectStore('files', { keyPath: 'id' })
        // Earlier texts of each note, on this device only: { id, noteId, at, title, body, text }.
        if (!db.objectStoreNames.contains('versions')) db.createObjectStore('versions', { keyPath: 'id' }).createIndex('noteId', 'noteId')
        // What the cards of links show, by address: { key, title, image, _item }. `image` is a small data: address or '',
        // `_item` the id of its file in OneDrive.
        if (!db.objectStoreNames.contains('previews')) db.createObjectStore('previews', { keyPath: 'key' })
        // Sync bookkeeping: delta link, deleted ids waiting to be pushed, last sync time.
        if (!db.objectStoreNames.contains('meta')) db.createObjectStore('meta', { keyPath: 'key' })
      }
      req.onsuccess = () => {
        const db = req.result
        // Another tab upgrading the database: let go so it isn't blocked.
        db.onversionchange = () => { db.close(); dbPromise = undefined }
        resolve(db)
      }
      req.onerror = () => reject(req.error)
    })
  }
  return dbPromise
}

async function tx(store, mode, fn) {
  const db = await openDb()
  return new Promise((resolve, reject) => {
    const t = db.transaction(store, mode)
    const result = fn(...[store].flat().map((name) => t.objectStore(name)))
    t.oncomplete = () => resolve(result?.result) // undefined when no record matches
    t.onerror = () => reject(t.error)
    t.onabort = () => reject(t.error)
  })
}

export const getAll = (store) => tx(store, 'readonly', (s) => s.getAll())
export const get = (store, id) => tx(store, 'readonly', (s) => s.get(id))
export const put = (store, value) => tx(store, 'readwrite', (s) => s.put(value))
// Save an edited note. The sync marker comes from the stored record, because the copy held by the UI can predate the last upload.
// Attachment upload state also comes from the stored record, for the same reason.
// The text being replaced goes into the note's history when it is worth keeping.
export const putNote = (note) => tx(['notes', 'versions'], 'readwrite', (s, versions) => {
  const req = s.get(note.id)
  req.onsuccess = () => {
    const stored = req.result
    if (stored && !sameText(stored, note)) addVersion(versions, stored, (last) => worthKeeping(stored, note, last))
    const up = new Map((stored?.attachments || []).filter((a) => a.uploaded).map((a) => [a.id, a]))
    const attachments = (note.attachments || []).map((a) => (up.has(a.id) && !a.uploaded
      ? { ...a, uploaded: true, driveItemId: up.get(a.id).driveItemId } : a))
    s.put({ ...note, attachments, _remote: stored?._remote ?? null })
  }
})

// ---- Note history ----

export const MAX_VERSIONS = 50
const MINUTE = 60_000
const sameText = (a, b) => a.title === b.title && a.body === b.body

// Notes are saved every few seconds while typing. Of those saves, keep the text as it was before a new round of edits,
// once every ten minutes in a long one, and before a large part of the text disappears.
function worthKeeping(before, after, last) {
  const now = Date.parse(after.updatedAt)
  const removed = before.text.length - after.text.length
  return !last || now - Date.parse(before.updatedAt) > 2 * MINUTE || now - Date.parse(last.at) > 10 * MINUTE ||
    (removed > 20 && removed > before.text.length * 0.3)
}

// Newest first.
const byAge = (a, b) => b.at.localeCompare(a.at)

function addVersion(store, note, wanted = () => true) {
  if (!note.title.trim() && !note.text.trim()) return { result: false }
  const added = { result: false }
  const req = store.index('noteId').getAll(note.id)
  req.onsuccess = () => {
    const list = req.result.sort(byAge)
    if (list.some((v) => sameText(v, note)) || !wanted(list[0])) return
    store.put({ id: crypto.randomUUID(), noteId: note.id, at: note.updatedAt, title: note.title, body: note.body, text: note.text })
    for (const old of list.slice(MAX_VERSIONS - 1)) store.delete(old.id)
    added.result = true
  }
  return added
}

// Puts a note's text in its history unless it is there already. Returns whether it was added.
export const keepVersion = (note) => tx('versions', 'readwrite', (s) => addVersion(s, note))
export const getVersions = async (noteId) => (await tx('versions', 'readonly', (s) => s.index('noteId').getAll(noteId))).sort(byAge)
export const removeVersions = (noteIds) => tx('versions', 'readwrite', (s) => {
  for (const noteId of noteIds) {
    const req = s.index('noteId').getAllKeys(noteId)
    req.onsuccess = () => { for (const key of req.result) s.delete(key) }
  }
})

// Changes a record in one step, so an edit made at the same moment is not lost. `change` gets the stored record, or undefined,
// and returns the record to save, a list of records, null to delete it, or undefined to leave it.
export const update = (store, id, change) => tx(store, 'readwrite', (s) => {
  const req = s.get(id)
  req.onsuccess = () => {
    const next = change(req.result)
    if (next === null) s.delete(id)
    else if (next !== undefined) for (const record of [next].flat()) s.put(record)
  }
})

export const remove = (store, id) => tx(store, 'readwrite', (s) => s.delete(id))
export const removeMany = (store, ids) =>
  tx(store, 'readwrite', (s) => ids.forEach((id) => s.delete(id)))

export const getMeta = async (key, fallback = null) => (await get('meta', key))?.value ?? fallback
export const setMeta = (key, value) => put('meta', { key, value })
export const updateMeta = (key, change, fallback = null) => update('meta', key, (m) => ({ key, value: change(m?.value ?? fallback) }))

export function getDeviceId() {
  let id = localStorage.getItem(`${SPACE}.deviceId`)
  if (!id) {
    id = crypto.randomUUID()
    localStorage.setItem(`${SPACE}.deviceId`, id)
  }
  return id
}

export function newNote(partial = {}) {
  const now = new Date().toISOString()
  return {
    id: crypto.randomUUID(),
    title: '',
    body: '', // HTML from the rich text editor
    text: '', // plain text of body, for search and previews
    folderId: null, // null = Inbox
    color: 'default',
    pinned: false,
    archived: false,
    trashed: false,
    trashedAt: null,
    labels: [],
    attachments: [],
    createdAt: now,
    updatedAt: now,
    deviceId: getDeviceId(),
    ...partial,
  }
}

export const TRASH_DAYS = 30

const escapeHtml = (s) => s.replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c])

// Alpha 0.1 stored plain text in body. Convert those notes to HTML once.
export function migrateNote(n) {
  if (n.text !== undefined) return null
  const text = n.body || ''
  const body = text ? text.split('\n').map((line) => `<p>${escapeHtml(line)}</p>`).join('') : ''
  return { folderId: null, ...n, body, text }
}
