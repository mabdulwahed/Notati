// Two-way sync between IndexedDB and the OneDrive app folder (Notati-structure.md, sections 4 and 5).
//
// Remote layout:  Apps/Notati/notes/<id>.json, labels.json, folders.json
// Local markers:  note._dirty (changed since last upload), note._remote = { itemId, eTag } (last known remote copy)
// Conflicts:      the most recently edited version keeps the note; the other is saved as a separate copy.
import * as db from '../db.js'

const NOTE_FILE = /^([0-9a-f-]{36})\.json$/i
const COLLECTIONS = { labels: 'labels.json', folders: 'folders.json' }

export const isDirty = (n) => !!n._dirty || !n._remote
const strip = ({ _dirty, _remote, ...rest }) => rest

export const CONFLICT_SUFFIX = { ar: ' (نسخة متعارضة)', en: ' (conflicting copy)' }

// Record that notes are being deleted forever, so their remote files are removed on the next sync.
// Call it before removing them: the stored records know the latest upload, the UI's copies may not.
export async function recordNoteDeletion(notes) {
  const pending = await db.getMeta('deletedNotes', [])
  for (const n of notes) {
    const itemId = ((await db.get('notes', n.id)) || n)._remote?.itemId
    if (itemId) pending.push({ id: n.id, itemId })
  }
  await db.setMeta('deletedNotes', pending)
}

export async function recordCollectionChange(name, deletedId) {
  await db.setMeta(`${name}Dirty`, true)
  if (deletedId) {
    const deleted = await db.getMeta(`${name}Deleted`, {})
    deleted[deletedId] = new Date().toISOString()
    await db.setMeta(`${name}Deleted`, deleted)
  }
}

export function mergeCollection(a, b) {
  const deleted = { ...b.deleted }
  for (const [id, at] of Object.entries(a.deleted)) if (!deleted[id] || at > deleted[id]) deleted[id] = at
  const byId = new Map()
  for (const item of [...b.items, ...a.items]) {
    const cur = byId.get(item.id)
    if (!cur || (item.updatedAt || '') > (cur.updatedAt || '')) byId.set(item.id, item)
  }
  const items = [...byId.values()]
    .filter((it) => !(deleted[it.id] && deleted[it.id] >= (it.updatedAt || '')))
    .sort((x, y) => x.id.localeCompare(y.id))
  return { items, deleted }
}

const canon = (c) => JSON.stringify({ items: [...c.items].sort((x, y) => x.id.localeCompare(y.id)), deleted: c.deleted })

export async function syncOnce(graph, { lang = 'ar' } = {}) {
  const changed = { notes: false, labels: false, folders: false }
  const now = () => new Date().toISOString()

  // Save a conflict loser as a new note so nothing is lost.
  const saveCopy = async (n) => {
    const copy = { ...strip(n), id: crypto.randomUUID(), title: (n.title || '') + CONFLICT_SUFFIX[lang], _dirty: true }
    await db.put('notes', copy)
  }

  // Merge one remote note into the local store. `local` may be undefined.
  const applyRemote = async (local, item, remote) => {
    const remoteRec = { ...remote, _remote: { itemId: item.id, eTag: item.eTag }, _dirty: false }
    if (!local || !isDirty(local)) {
      await db.put('notes', remoteRec)
    } else if (remote.updatedAt === local.updatedAt) {
      await db.put('notes', { ...local, _remote: remoteRec._remote, _dirty: false })
    } else if (remote.updatedAt > local.updatedAt) {
      await db.put('notes', remoteRec)
      await saveCopy(local)
    } else {
      // Local edit is newer: keep it (still dirty, now based on the remote eTag) and keep the remote version as a copy.
      await db.put('notes', { ...local, _remote: remoteRec._remote, _dirty: true })
      await saveCopy(remote)
    }
    changed.notes = true
  }

  // 1. Pull changes from OneDrive.
  const firstSync = !(await db.getMeta('deltaLink'))
  let res
  try {
    res = await graph.delta(await db.getMeta('deltaLink'))
  } catch (e) {
    if (e.status !== 410) throw e // 410: delta link expired, start over
    res = await graph.delta(null)
  }
  const notes = await db.getAll('notes')
  const byId = new Map(notes.map((n) => [n.id, n]))
  const byItem = new Map(notes.filter((n) => n._remote).map((n) => [n._remote.itemId, n]))
  const touchedCollections = new Set()
  const deletedHere = new Set((await db.getMeta('deletedNotes', [])).map((d) => d.itemId))

  for (const item of res.items) {
    if (item.deleted) {
      const local = byItem.get(item.id)
      if (!local) continue
      if (isDirty(local)) await db.put('notes', { ...local, _remote: null }) // edited here: upload it again
      else await db.remove('notes', local.id)
      changed.notes = true
      continue
    }
    if (!item.file) continue
    for (const [name, file] of Object.entries(COLLECTIONS)) if (item.name === file) touchedCollections.add(name)
    const m = item.name?.match(NOTE_FILE)
    if (!m || deletedHere.has(item.id)) continue // deleted here: step 3 removes the remote file
    const local = byId.get(m[1])
    if (local?._remote?.eTag === item.eTag) continue // our own upload
    const remote = await graph.readJson(item)
    if (!remote?.id) continue
    await applyRemote(local, item, remote)
  }

  // 2. Labels and folders: merge whole lists by id, newest edit wins, deletions remembered.
  for (const [name, file] of Object.entries(COLLECTIONS)) {
    const dirty = await db.getMeta(`${name}Dirty`, false)
    if (!dirty && !firstSync && !touchedCollections.has(name)) continue
    const local = { items: await db.getAll(name), deleted: await db.getMeta(`${name}Deleted`, {}) }
    const remoteFile = await graph.readJsonAt(file)
    const remote = remoteFile?.data?.items ? { items: remoteFile.data.items, deleted: remoteFile.data.deleted || {} } : { items: [], deleted: {} }
    const merged = mergeCollection(local, remote)
    if (!remoteFile || canon(merged) !== canon(remote)) {
      await graph.writeJson(file, { ...merged, updatedAt: now() }, remoteFile?.item?.eTag)
    }
    if (canon(merged) !== canon(local)) {
      const keep = new Set(merged.items.map((i) => i.id))
      await db.removeMany(name, local.items.filter((i) => !keep.has(i.id)).map((i) => i.id))
      for (const it of merged.items) await db.put(name, it)
      changed[name] = true
    }
    await db.setMeta(`${name}Deleted`, merged.deleted)
    await db.setMeta(`${name}Dirty`, false)
  }

  // 3. Push deletions.
  const pending = await db.getMeta('deletedNotes', [])
  for (const d of pending) await graph.remove(d.itemId)
  if (pending.length) await db.setMeta('deletedNotes', [])

  // 4. Push local edits.
  for (const note of (await db.getAll('notes')).filter(isDirty)) {
    let r
    try {
      r = await graph.writeJson(`notes/${note.id}.json`, strip(note), note._remote?.eTag)
    } catch (e) {
      if (e.status !== 412) throw e
      // Changed on another device since we last looked: resolve now, upload on the next sync.
      const remoteFile = await graph.readJsonAt(`notes/${note.id}.json`)
      if (remoteFile) await applyRemote(await db.get('notes', note.id), remoteFile.item, remoteFile.data)
      continue
    }
    const latest = await db.get('notes', note.id)
    if (!latest) continue
    // If the note was edited again while uploading, keep it dirty so that edit goes up next time.
    await db.put('notes', { ...latest, _remote: { itemId: r.id, eTag: r.eTag }, _dirty: latest.updatedAt !== note.updatedAt })
  }

  await db.setMeta('deltaLink', res.deltaLink)
  await db.setMeta('lastSync', now())
  return changed
}

// After signing out, forget everything tied to that OneDrive so a later sign-in uploads all notes afresh.
export async function resetSyncState() {
  for (const n of await db.getAll('notes')) if (n._remote || !n._dirty) await db.put('notes', { ...n, _remote: null, _dirty: true })
  await db.setMeta('deltaLink', null)
  await db.setMeta('deletedNotes', [])
  await db.setMeta('labelsDirty', true)
  await db.setMeta('foldersDirty', true)
  await db.setMeta('lastSync', null)
}
