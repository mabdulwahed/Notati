// Attachment bytes in OneDrive: Apps/Notati/attachments/<note-id>/<original name>.
// An attachment record carries { uploaded, driveItemId } once its bytes are in OneDrive.
import * as db from '../db.js'

const SMALL = 4 * 1024 * 1024 // simple upload limit
const CHUNK = 320 * 1024 * 10 // upload sessions need multiples of 320 KiB
const LARGE = 10 * 1024 * 1024 // with "Wi-Fi only", videos and files above this wait for Wi-Fi

export const wifiOnly = () => (globalThis.localStorage?.getItem('notati.wifiOnly') ?? '1') === '1'
export const onCellular = () => globalThis.navigator?.connection?.type === 'cellular'
const mustWait = (att) => att.type === 'video' || att.size > LARGE

const cleanName = (name) => name.replace(/["*:<>?/\\|]/g, '_').replace(/[. ]+$/, '') || 'file'

// Two attachments with the same name in one note get " (2)", " (3)"... so neither replaces the other.
function remoteName(note, att) {
  const same = note.attachments.filter((a) => a.name === att.name)
  const i = same.findIndex((a) => a.id === att.id)
  if (i <= 0) return cleanName(att.name)
  const dot = att.name.lastIndexOf('.')
  return cleanName(dot > 0 ? `${att.name.slice(0, dot)} (${i + 1})${att.name.slice(dot)}` : `${att.name} (${i + 1})`)
}

async function uploadBlob(graph, path, blob, att, onProgress) {
  if (blob.size <= SMALL) {
    onProgress?.({ name: att.name, pct: 0 })
    return graph.uploadSmall(path, blob)
  }
  // Large files go up in pieces; an interrupted upload continues where it stopped.
  const sessions = await db.getMeta('uploadSessions', {})
  let url = sessions[att.id]
  let offset = url ? await graph.uploadSessionOffset(url) : null
  if (offset === null) {
    url = (await graph.createUploadSession(path)).uploadUrl
    offset = 0
    await db.setMeta('uploadSessions', { ...sessions, [att.id]: url })
  }
  for (;;) {
    const end = Math.min(offset + CHUNK, blob.size)
    onProgress?.({ name: att.name, pct: Math.round((offset / blob.size) * 100) })
    const item = await graph.uploadChunk(url, blob, offset, end)
    if (item) {
      const left = await db.getMeta('uploadSessions', {})
      delete left[att.id]
      await db.setMeta('uploadSessions', left)
      return item
    }
    offset = end
  }
}

// Upload every attachment that is on this device but not yet in OneDrive.
export async function uploadPending(graph, { allowLarge = true, onProgress } = {}) {
  const result = { uploaded: 0, waiting: 0 }
  const known = new Map() // attachment id -> drive item id (conflict copies share attachments)
  for (const n of await db.getAll('notes')) for (const a of n.attachments || []) if (a.uploaded && a.driveItemId) known.set(a.id, a.driveItemId)

  for (const note of await db.getAll('notes')) {
    for (const att of note.attachments || []) {
      if (att.uploaded) continue
      let itemId = known.get(att.id)
      if (!itemId) {
        const rec = await db.get('files', att.id)
        if (!rec?.blob) continue // its bytes are on another device
        if (!allowLarge && mustWait(att)) { result.waiting++; continue }
        itemId = (await uploadBlob(graph, `attachments/${note.id}/${remoteName(note, att)}`, rec.blob, att, onProgress)).id
        known.set(att.id, itemId)
        result.uploaded++
      }
      let found = false
      await db.update('notes', note.id, (latest) => {
        found = !!latest?.attachments.some((a) => a.id === att.id)
        if (!found) return undefined
        return { ...latest, _dirty: true, attachments: latest.attachments.map((a) => (a.id === att.id ? { ...a, uploaded: true, driveItemId: itemId } : a)) }
      })
      if (!found) {
        // Removed while uploading: don't leave an orphan in OneDrive.
        if (!(await db.getAll('notes')).some((n) => n.attachments.some((a) => a.id === att.id))) await graph.remove(itemId)
      }
    }
  }
  return result
}

// Remember attachments whose OneDrive copies should go to the OneDrive recycle bin on the next sync.
export async function recordFileDeletion(attachments) {
  const ids = attachments.filter((a) => a.uploaded && a.driveItemId).map((a) => a.driveItemId)
  if (!ids.length) return
  await db.updateMeta('deletedFiles', (list) => [...list, ...ids], [])
}

export async function pushFileDeletions(graph) {
  const pending = await db.getMeta('deletedFiles', [])
  if (!pending.length) return
  const inUse = new Set((await db.getAll('notes')).flatMap((n) => n.attachments.map((a) => a.driveItemId)).filter(Boolean))
  for (const id of pending) if (!inUse.has(id)) await graph.remove(id)
  const done = new Set(pending)
  await db.updateMeta('deletedFiles', (list) => list.filter((id) => !done.has(id)), [])
}

// After a note changed on another device, drop local bytes of attachments that no note uses any more.
export async function dropUnusedLocalFiles(attachmentIds) {
  if (!attachmentIds.length) return
  const used = new Set((await db.getAll('notes')).flatMap((n) => n.attachments.map((a) => a.id)))
  await db.removeMany('files', attachmentIds.filter((id) => !used.has(id)))
}

// Bring an attachment's thumbnail ('thumb'), sharp preview ('preview') or full file ('blob') onto this device. Returns the blob, or null if unavailable.
const inflight = new Map()
export function ensureLocal(graph, att, which) {
  const key = `${att.id}:${which}`
  if (!inflight.has(key)) {
    inflight.set(key, (async () => {
      const rec = await db.get('files', att.id)
      if (rec?.[which]) return rec[which]
      if (!att.uploaded || !att.driveItemId) return null
      let blob = which === 'blob' ? await graph.download(att.driveItemId) : await graph.thumbnail(att.driveItemId, which === 'preview')
      if (!blob) return null
      if (which === 'blob' && blob.type !== att.mime) blob = new Blob([blob], { type: att.mime })
      await db.update('files', att.id, (cur) => ({ ...(cur || { id: att.id, blob: null, thumb: null }), [which]: blob }))
      return blob
    })().finally(() => inflight.delete(key)))
  }
  return inflight.get(key)
}
