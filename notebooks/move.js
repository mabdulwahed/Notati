// The trial of 0.1 was at this address, with a database of its own. This brings what was written there into the app, once, and
// opens it. The folder can be deleted when nobody has the old address any more.
import * as db from '../src/db.js'

const OLD = 'notebooks'
const request = (req) => new Promise((resolve, reject) => { req.onsuccess = () => resolve(req.result); req.onerror = () => reject(req.error) })

async function move() {
  if (!(await indexedDB.databases()).some((d) => d.name === OLD)) return
  const old = await request(indexedDB.open(OLD))
  const all = async (store) => (old.objectStoreNames.contains(store) ? request(old.transaction(store).objectStore(store).getAll()) : [])
  for (const store of ['folders', 'labels']) {
    for (const item of await all(store)) {
      const here = await db.get(store, item.id)
      if (!here || (item.updatedAt || '') > (here.updatedAt || '')) await db.put(store, item)
    }
    await db.setMeta(`${store}Dirty`, crypto.randomUUID())
  }
  for (const store of ['files', 'versions']) for (const item of await all(store)) if (!(await db.get(store, item.id))) await db.put(store, item)
  for (const note of await all('notes')) {
    if (note._remote && !note._dirty) continue // already in OneDrive, and comes from there
    const here = await db.get('notes', note.id)
    if (here && here.updatedAt >= note.updatedAt) continue
    if (here) await db.keepVersion(here)
    await db.put('notes', { ...note, _remote: here?._remote ?? null, _dirty: true })
  }
  old.close()
  await request(indexedDB.deleteDatabase(OLD))
  for (const key of Object.keys(localStorage)) if (key.startsWith(`${OLD}.`)) localStorage.removeItem(key)
}

async function open() {
  try {
    await move()
    for (const r of await navigator.serviceWorker?.getRegistrations() ?? []) if (r.scope.endsWith(`/${OLD}/`)) await r.unregister()
    for (const key of await caches.keys()) if (key.startsWith(`${OLD}-`)) await caches.delete(key)
  } catch (e) { return void (document.body.textContent = `تعذّر نقل الملاحظات. أعد تحميل الصفحة. ${e.message}`) }
  location.replace('../')
}
open()
