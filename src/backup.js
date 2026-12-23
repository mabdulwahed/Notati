// A backup is one ZIP file: notati.json with every note, folder and label, and files/<attachment id>/<name> with the attachments.
import * as db from './db.js'
import { makeThumb } from './thumbs.js'
import { strip, recordCollectionChange } from './sync/engine.js'
import { ZipWriter, readZip, NotAZip } from './zip.js'

const DATA = 'notati.json'
const FORMAT = 1
const pathOf = (att) => `files/${att.id}/${att.name.replace(/[\\/:*?"<>|\u0000-\u001f]/g, '_')}`

export class NotABackup extends Error {}

// `download(att)` fetches an attachment that is only in OneDrive, or null. Returns { blob, notes, files, missing }.
export async function createBackup({ download, onProgress } = {}) {
  const zip = new ZipWriter()
  const notes = (await db.getAll('notes')).map(strip)
  const data = { app: 'notati', format: FORMAT, createdAt: new Date().toISOString(), notes,
    folders: await db.getAll('folders'), labels: await db.getAll('labels') }
  await zip.add(DATA, new Blob([JSON.stringify(data)], { type: 'application/json' }))
  const attachments = [...new Map(notes.flatMap((n) => n.attachments).map((a) => [a.id, a])).values()] // conflict copies share files
  let files = 0
  let missing = 0
  for (const [i, att] of attachments.entries()) {
    onProgress?.(i + 1, attachments.length)
    const blob = (await db.get('files', att.id))?.blob || await download?.(att).catch(() => null)
    if (blob) { await zip.add(pathOf(att), blob); files++ } else missing++
  }
  return { blob: zip.finish(), notes: notes.length, files, missing }
}

// Brings back what is missing and never replaces a note that is already here: where its text differs, the text from the backup
// goes into that note's history. Returns { added, inHistory, same, missing }.
export async function restoreBackup(file, { onProgress } = {}) {
  let entries
  let data
  try {
    entries = await readZip(file)
    const entry = entries.get(DATA)
    if (!entry) throw new NotABackup()
    data = JSON.parse(await (await entry()).text())
  } catch (e) {
    if (e instanceof NotABackup) throw e
    throw e instanceof NotAZip || e instanceof SyntaxError || e instanceof TypeError || e instanceof RangeError ? new NotABackup() : e
  }
  if (data.app !== 'notati' || data.format > FORMAT || !Array.isArray(data.notes)) throw new NotABackup()

  // Folders and labels first. One that was deleted since the backup counts as new, so its deletion on other devices does not remove it again.
  for (const name of ['folders', 'labels']) {
    const here = new Set((await db.getAll(name)).map((x) => x.id))
    const back = (data[name] || []).filter((x) => !here.has(x.id))
    for (const item of back) await db.put(name, { ...item, updatedAt: new Date().toISOString() })
    if (back.length) await recordCollectionChange(name)
  }

  const result = { added: 0, inHistory: 0, same: 0, missing: 0 }
  for (const [i, note] of data.notes.entries()) {
    onProgress?.(i + 1, data.notes.length)
    const here = await db.get('notes', note.id)
    if (here) {
      if (here.title === note.title && here.body === note.body) result.same++
      else if (await db.keepVersion(note)) result.inHistory++
      else result.same++ // already in the history
      continue
    }
    const attachments = []
    for (const att of note.attachments || []) {
      let rec = await db.get('files', att.id)
      const entry = entries.get(pathOf(att))
      if (!rec?.blob && entry) {
        const blob = new Blob([await entry()], { type: att.mime })
        rec = { id: att.id, blob, thumb: await makeThumb(blob, att.type) }
        await db.put('files', rec)
      }
      if (!rec?.blob && !att.uploaded) result.missing++
      // The copy in OneDrive may be gone, so upload it again. That replaces the file where it still exists.
      attachments.push(rec?.blob ? { ...att, uploaded: false, driveItemId: '' } : att)
    }
    await db.put('notes', { ...strip(note), attachments, _remote: null, _dirty: true })
    result.added++
  }
  return result
}
