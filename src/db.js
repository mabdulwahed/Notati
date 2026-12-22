// Local storage layer on IndexedDB. Shapes follow Notati-structure.md (section 3),
// so phase 2 can sync the same records to OneDrive without a migration.

const DB_NAME = 'notati'
const DB_VERSION = 1

let dbPromise

function openDb() {
  if (!dbPromise) {
    dbPromise = new Promise((resolve, reject) => {
      const req = indexedDB.open(DB_NAME, DB_VERSION)
      req.onupgradeneeded = () => {
        const db = req.result
        if (!db.objectStoreNames.contains('notes')) db.createObjectStore('notes', { keyPath: 'id' })
        if (!db.objectStoreNames.contains('labels')) db.createObjectStore('labels', { keyPath: 'id' })
      }
      req.onsuccess = () => resolve(req.result)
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
    t.oncomplete = () => resolve(result?.result ?? result)
    t.onerror = () => reject(t.error)
    t.onabort = () => reject(t.error)
  })
}

export const getAll = (store) => tx(store, 'readonly', (s) => s.getAll())
export const put = (store, value) => tx(store, 'readwrite', (s) => s.put(value))
export const remove = (store, id) => tx(store, 'readwrite', (s) => s.delete(id))
export const removeMany = (store, ids) =>
  tx(store, 'readwrite', (s) => ids.forEach((id) => s.delete(id)))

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
    body: '',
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
