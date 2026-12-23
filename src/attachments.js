import { useEffect, useState } from 'react'
import * as db from './db.js'
import { cacheFolderSize, cancelTempFile, clearCacheFolder, isNative, openBlobInApp, openUriInApp, tempFile, uriForPage } from './native.js'
import { graph } from './sync/remote.js'
import { ensureLocal } from './sync/files.js'
import { makeThumb } from './thumbs.js'

const kindOf = (mime) => (mime.startsWith('image/') ? 'image' : mime.startsWith('video/') ? 'video' : 'file')

// Store picked files on the device and return attachment records.
export async function addFiles(files) {
  const out = []
  for (const file of files) {
    const mime = file.type || 'application/octet-stream'
    const type = kindOf(mime)
    const thumb = await makeThumb(file, type)
    const id = crypto.randomUUID()
    await db.put('files', { id, blob: file, thumb })
    out.push({ id, name: file.name, type, mime, size: file.size, driveItemId: '', uploaded: false, hasThumb: !!thumb })
  }
  return out
}

export const deleteFiles = (ids) => (ids.length ? db.removeMany('files', ids) : Promise.resolve())

// Bytes of an attachment, fetched from OneDrive when they are not on this device yet (null if unavailable).
const getFileBlob = (att, which) => ensureLocal(graph, att, which).catch((e) => { console.warn('attachment fetch failed', e); return null })

// The full file, only if it is already on this device.
const localBlob = async (att) => (await db.get('files', att.id))?.blob || null

// The best picture of an attachment short of downloading the full file: that file where it is here, or a large preview from OneDrive.
async function sharpBlob(att) {
  const blob = await localBlob(att)
  if (!blob) return getFileBlob(att, 'preview')
  return att.type === 'image' ? blob : null
}

const MB = 1024 * 1024
export const KEEP_SIZES = [5, 10, 25, 50, 100] // MB
// The size up to which files opened from OneDrive stay on this phone, in MB. Apart from the Wi-Fi limit for uploads.
export const keepUpTo = () => Number(localStorage.getItem('notati.keepUpTo')) || 10
export const setKeepUpTo = (mb) => localStorage.setItem('notati.keepUpTo', mb)

// On Android a larger file that came from another device is not kept: it is downloaded to the cache each time it is needed.
// One that was added on this phone always stays.
export const isTemporary = async (att) => isNative && att.uploaded && att.size > keepUpTo() * MB && !(await localBlob(att))

const downloads = new Map() // attachment id -> { promise, listeners, cancelled }
const stopIfCancelled = (d) => { if (d.cancelled) throw Object.assign(new Error('Cancelled'), { code: 'CANCELLED' }) }

async function fetchTemp(att, d) {
  const getUrl = async () => {
    const item = await graph.item(att.driveItemId)
    stopIfCancelled(d)
    return item['@microsoft.graph.downloadUrl']
  }
  const uri = await tempFile(att, getUrl, (done) => d.listeners.forEach((fn) => fn(done)))
  stopIfCancelled(d)
  return uri
}

async function getTempFile(att, onProgress) {
  let d = downloads.get(att.id)
  if (!d) {
    d = { listeners: new Set(), cancelled: false }
    downloads.set(att.id, d)
    d.promise = fetchTemp(att, d).finally(() => { if (downloads.get(att.id) === d) downloads.delete(att.id) })
  }
  d.listeners.add(onProgress)
  try { return await d.promise } finally { d.listeners.delete(onProgress) }
}

export function cancelDownload(att) {
  const d = downloads.get(att.id)
  if (!d) return
  d.cancelled = true
  downloads.delete(att.id)
  cancelTempFile(att.id)
}

// Frees files over the limit that were kept before: by earlier versions, which kept them all, or under a higher limit.
// Only when it is certain that OneDrive has them. Files added on this phone are stored as File, downloaded ones as Blob.
export async function freeKeptDownloads() {
  if (!isNative) return
  const limit = keepUpTo()
  const freedAbove = await db.getMeta('freedAbove', Infinity)
  if (limit > freedAbove) await db.setMeta('freedAbove', limit) // larger files stay from now on
  if (limit >= freedAbove) return
  for (const note of await db.getAll('notes')) {
    for (const att of note.attachments || []) {
      if (!att.uploaded || !att.driveItemId || att.size <= limit * MB) continue
      const rec = await db.get('files', att.id)
      if (!rec?.blob || rec.blob instanceof File) continue
      const item = await graph.item(att.driveItemId).catch((e) => { if (e.status === 404) return null; throw e })
      if (item?.size === rec.blob.size) await db.update('files', att.id, (cur) => cur && { ...cur, blob: null })
    }
  }
  await db.setMeta('freedAbove', limit)
}

// What this device keeps only to save a second download: copies of files and pictures that OneDrive has. Files added here are not
// among them. Without `signedIn` they could not be fetched again, so only the copies made for other apps count.
async function cachedCopies(signedIn) {
  if (!signedIn) return []
  const files = new Map((await db.getAll('files')).map((f) => [f.id, f]))
  return (await db.getAll('notes')).flatMap((n) => n.attachments || []).filter((a) => a.uploaded && a.driveItemId && files.has(a.id)).map((att) => {
    const rec = files.get(att.id)
    const added = rec.blob instanceof File
    return { att, blob: added ? null : rec.blob, small: (added ? [rec.preview] : [rec.preview, rec.thumb]).filter(Boolean), added }
  }).filter((c) => c.blob || c.small.length)
}

export async function cacheUse(signedIn) {
  const copies = await cachedCopies(signedIn)
  return copies.reduce((sum, c) => sum + [c.blob, ...c.small].reduce((n, b) => n + (b?.size || 0), 0), await cacheFolderSize())
}

// Fails without a connection, and leaves a full file whose copy in OneDrive is gone or different.
export async function clearCache(signedIn) {
  await clearCacheFolder()
  for (const { att, blob, added } of await cachedCopies(signedIn)) {
    const item = await graph.item(att.driveItemId).catch((e) => { if (e.status === 404) return null; throw e })
    if (!item || (blob && item.size !== blob.size)) continue
    await db.update('files', att.id, (cur) => cur && { ...cur, preview: null, ...(added ? {} : { thumb: null, blob: cur.blob instanceof File ? cur.blob : null }) })
  }
}

// Object URL for an attachment's thumbnail or full file, revoked on unmount.
// `which` is 'thumb', 'blob' or 'sharp' (the best picture that needs no download of the full file).
// state: 'loading' while fetching, 'missing' when it can't be had (not uploaded yet, or offline), 'noSpace' when it does not fit.
// `done` is the number of bytes fetched so far, for large files on Android.
export function useFileUrl(att, which = 'thumb', enabled = true) {
  const [res, setRes] = useState({ url: null, state: 'loading' })
  const key = `${att.id}:${att.uploaded}:${which}`
  useEffect(() => {
    if (!enabled) return
    let alive = true
    let u
    setRes({ url: null, state: 'loading' })
    const load = async () => {
      if (which !== 'blob' || !(await isTemporary(att))) return which === 'sharp' ? sharpBlob(att) : getFileBlob(att, which)
      const uri = await getTempFile(att, (done) => { if (alive) setRes({ url: null, state: 'loading', done }) })
      if (alive) setRes({ url: uriForPage(uri), state: 'ready' })
    }
    load().then((blob) => {
      if (!alive || blob === undefined) return
      if (blob) { u = URL.createObjectURL(blob); setRes({ url: u, state: 'ready' }) } else setRes({ url: null, state: 'missing' })
    }).catch((e) => {
      console.warn('attachment fetch failed', e)
      if (alive) setRes({ url: null, state: e.code === 'NO_SPACE' ? 'noSpace' : 'missing' })
    })
    return () => {
      alive = false
      if (u) URL.revokeObjectURL(u)
      if (which === 'blob') cancelDownload(att)
    }
  }, [key, enabled]) // eslint-disable-line react-hooks/exhaustive-deps
  return res
}

export class NotHereError extends Error {}

export async function openFile(att, onProgress = () => {}) {
  if (await isTemporary(att)) return openUriInApp(await getTempFile(att, onProgress), att)
  const blob = await getFileBlob(att, 'blob')
  if (!blob) throw new NotHereError(att.uploaded ? 'download failed' : 'not uploaded yet')
  if (isNative) return openBlobInApp(blob, att)
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  // Browsers can show PDFs, plain text and media. Everything else downloads with its original name: a web page or an SVG
  // opened here would run its scripts as part of this app.
  if (!/^(application\/pdf|text\/plain|image\/(?!svg)|video\/|audio\/)/.test(att.mime)) a.download = att.name
  a.target = '_blank'
  a.rel = 'noopener'
  a.click()
  setTimeout(() => URL.revokeObjectURL(url), 60000)
}

// Space used on this device by note records with their history and by attachment files with their thumbnails.
export async function storageUse() {
  const [notes, labels, folders, files, versions] = await Promise.all(['notes', 'labels', 'folders', 'files', 'versions'].map(db.getAll))
  return {
    notes: notes.length,
    noteBytes: new Blob([JSON.stringify([notes, labels, folders, versions])]).size,
    files: files.filter((f) => f.blob).length,
    fileBytes: files.reduce((sum, f) => sum + (f.blob?.size || 0) + (f.thumb?.size || 0) + (f.preview?.size || 0), 0),
  }
}

export function formatSize(bytes, lang) {
  const units = lang === 'ar' ? ['بايت', 'ك.ب', 'م.ب', 'ج.ب'] : ['B', 'KB', 'MB', 'GB']
  let i = 0
  let n = bytes
  while (n >= 1024 && i < units.length - 1) { n /= 1024; i++ }
  return `${n.toLocaleString(lang, { maximumFractionDigits: i ? 1 : 0 })} ${units[i]}`
}
