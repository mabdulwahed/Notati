import { useEffect, useState } from 'react'
import * as db from './db.js'
import { isNative, openBlobInApp } from './native.js'
import { graph } from './sync/remote.js'
import { ensureLocal } from './sync/files.js'

const THUMB_MAX = 480

const kindOf = (mime) => (mime.startsWith('image/') ? 'image' : mime.startsWith('video/') ? 'video' : 'file')

function canvasToBlob(source, w, h) {
  const scale = Math.min(1, THUMB_MAX / Math.max(w, h))
  const canvas = document.createElement('canvas')
  canvas.width = Math.round(w * scale)
  canvas.height = Math.round(h * scale)
  canvas.getContext('2d').drawImage(source, 0, 0, canvas.width, canvas.height)
  return new Promise((r) => canvas.toBlob(r, 'image/jpeg', 0.8))
}

async function imageThumb(blob) {
  const bmp = await createImageBitmap(blob)
  const thumb = await canvasToBlob(bmp, bmp.width, bmp.height)
  bmp.close()
  return thumb
}

function videoThumb(blob) {
  return new Promise((resolve) => {
    const url = URL.createObjectURL(blob)
    const v = document.createElement('video')
    v.muted = true
    v.playsInline = true
    v.preload = 'metadata'
    const done = (val) => { URL.revokeObjectURL(url); resolve(val) }
    v.onloadeddata = () => { v.currentTime = Math.min(0.5, (v.duration || 1) / 2) }
    v.onseeked = async () => done(await canvasToBlob(v, v.videoWidth, v.videoHeight).catch(() => null))
    v.onerror = () => done(null)
    setTimeout(() => done(null), 8000)
    v.src = url
  })
}

// Store picked files on the device and return attachment records (Notati-structure.md, section 3).
export async function addFiles(files) {
  const out = []
  for (const file of files) {
    const mime = file.type || 'application/octet-stream'
    const type = kindOf(mime)
    let thumb = null
    try {
      if (type === 'image') thumb = await imageThumb(file)
      else if (type === 'video') thumb = await videoThumb(file)
    } catch { thumb = null }
    const id = crypto.randomUUID()
    await db.put('files', { id, blob: file, thumb })
    out.push({ id, name: file.name, type, mime, size: file.size, driveItemId: '', uploaded: false, hasThumb: !!thumb })
  }
  return out
}

export const deleteFiles = (ids) => (ids.length ? db.removeMany('files', ids) : Promise.resolve())

// Bytes of an attachment, fetched from OneDrive when they are not on this device yet (null if unavailable).
export const getFileBlob = (att, which) => ensureLocal(graph, att, which).catch((e) => { console.warn('attachment fetch failed', e); return null })

// The full file, only if it is already on this device.
const localBlob = async (att) => (await db.get('files', att.id))?.blob || null

// Object URL for an attachment's thumbnail or full file, revoked on unmount.
// `which` is 'thumb', 'blob' or 'local' (the full file, never downloaded).
// state: 'loading' while fetching, 'missing' when it can't be had (not uploaded yet, or offline).
export function useFileUrl(att, which = 'thumb', enabled = true) {
  const [res, setRes] = useState({ url: null, state: 'loading' })
  const key = `${att.id}:${att.uploaded}:${which}`
  useEffect(() => {
    if (!enabled) return
    let alive = true
    let u
    setRes({ url: null, state: 'loading' })
    const load = which === 'local' ? localBlob(att) : getFileBlob(att, which)
    load.then((blob) => {
      if (!alive) return
      if (blob) { u = URL.createObjectURL(blob); setRes({ url: u, state: 'ready' }) } else setRes({ url: null, state: 'missing' })
    })
    return () => { alive = false; if (u) URL.revokeObjectURL(u) }
  }, [key, enabled]) // eslint-disable-line react-hooks/exhaustive-deps
  return res
}

export class NotHereError extends Error {}

export async function openFile(att) {
  const blob = await getFileBlob(att, 'blob')
  if (!blob) throw new NotHereError(att.uploaded ? 'download failed' : 'not uploaded yet')
  if (isNative) return openBlobInApp(blob, att)
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  // Browsers can show PDFs, text and media; everything else downloads with its original name.
  if (!/^(application\/pdf|text\/|image\/|video\/|audio\/)/.test(att.mime)) a.download = att.name
  a.target = '_blank'
  a.rel = 'noopener'
  a.click()
  setTimeout(() => URL.revokeObjectURL(url), 60000)
}

// Space used on this device by note records and by attachment files with their thumbnails.
export async function storageUse() {
  const [notes, labels, folders, files] = await Promise.all(['notes', 'labels', 'folders', 'files'].map(db.getAll))
  return {
    notes: notes.length,
    noteBytes: new Blob([JSON.stringify([notes, labels, folders])]).size,
    files: files.filter((f) => f.blob).length,
    fileBytes: files.reduce((sum, f) => sum + (f.blob?.size || 0) + (f.thumb?.size || 0), 0),
  }
}

export function formatSize(bytes, lang) {
  const units = lang === 'ar' ? ['بايت', 'ك.ب', 'م.ب', 'ج.ب'] : ['B', 'KB', 'MB', 'GB']
  let i = 0
  let n = bytes
  while (n >= 1024 && i < units.length - 1) { n /= 1024; i++ }
  return `${n.toLocaleString(lang, { maximumFractionDigits: i ? 1 : 0 })} ${units[i]}`
}
