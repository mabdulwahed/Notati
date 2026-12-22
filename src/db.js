// Local storage layer on IndexedDB. Shapes follow Notati-structure.md (section 3),
// so phase 2 can sync the same records to OneDrive without a migration.

const DB_NAME = 'notati'
const DB_VERSION = 3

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
        // Attachment bytes stay on the device in alpha: { id, blob, thumb }. Phase 3 uploads them to OneDrive.
        if (!db.objectStoreNames.contains('files')) db.createObjectStore('files', { keyPath: 'id' })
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
    const s = t.objectStore(store)
    const result = fn(s)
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
export const putNote = (note) => tx('notes', 'readwrite', (s) => {
  const req = s.get(note.id)
  req.onsuccess = () => {
    const stored = req.result
    const up = new Map((stored?.attachments || []).filter((a) => a.uploaded).map((a) => [a.id, a]))
    const attachments = (note.attachments || []).map((a) => (up.has(a.id) && !a.uploaded
      ? { ...a, uploaded: true, driveItemId: up.get(a.id).driveItemId } : a))
    s.put({ ...note, attachments, _remote: stored?._remote ?? null })
  }
})
export const remove = (store, id) => tx(store, 'readwrite', (s) => s.delete(id))
export const removeMany = (store, ids) =>
  tx(store, 'readwrite', (s) => ids.forEach((id) => s.delete(id)))

export const getMeta = async (key, fallback = null) => (await get('meta', key))?.value ?? fallback
export const setMeta = (key, value) => put('meta', { key, value })

export function getDeviceId() {
  let id = localStorage.getItem('notati.deviceId')
  if (!id) {
    id = crypto.randomUUID()
    localStorage.setItem('notati.deviceId', id)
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
