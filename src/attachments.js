import { useEffect, useState } from 'react'
import * as db from './db.js'
import { isNative, openBlobInApp } from './native.js'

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

// Object URL for an attachment's thumbnail or full file, revoked on unmount.
export function useFileUrl(id, which = 'thumb') {
  const [url, setUrl] = useState(null)
  useEffect(() => {
    let alive = true
    let u
    db.get('files', id).then((rec) => {
      const blob = rec && (which === 'thumb' ? rec.thumb : rec.blob)
      if (alive && blob) { u = URL.createObjectURL(blob); setUrl(u) }
    })
    return () => { alive = false; if (u) URL.revokeObjectURL(u) }
  }, [id, which])
  return url
}

export async function openFile(att) {
  const rec = await db.get('files', att.id)
  if (!rec) return
  if (isNative) return openBlobInApp(rec.blob, att)
  const url = URL.createObjectURL(rec.blob)
  const a = document.createElement('a')
  a.href = url
  // Browsers can show PDFs, text and media; everything else downloads with its original name.
  if (!/^(application\/pdf|text\/|image\/|video\/|audio\/)/.test(att.mime)) a.download = att.name
  a.target = '_blank'
  a.rel = 'noopener'
  a.click()
  setTimeout(() => URL.revokeObjectURL(url), 60000)
}

export function formatSize(bytes, lang) {
  const units = lang === 'ar' ? ['بايت', 'ك.ب', 'م.ب', 'ج.ب'] : ['B', 'KB', 'MB', 'GB']
  let i = 0
  let n = bytes
  while (n >= 1024 && i < units.length - 1) { n /= 1024; i++ }
  return `${n.toLocaleString(lang, { maximumFractionDigits: i ? 1 : 0 })} ${units[i]}`
}
