// Small previews of photos and videos.
const THUMB_MAX = 480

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

// Null when the file has no preview or can't be read.
export async function makeThumb(blob, type) {
  try {
    if (type === 'image') return await imageThumb(blob)
    if (type === 'video') return await videoThumb(blob)
  } catch { /* a format this device can't show */ }
  return null
}
