// What the Android app needs beyond the web version. Everything here does nothing in a browser.
import { Capacitor, SystemBars, SystemBarsStyle, registerPlugin } from '@capacitor/core'
import { App } from '@capacitor/app'
import { Directory, Filesystem } from '@capacitor/filesystem'
import { goBack } from './back.js'

export const isNative = Capacitor.isNativePlatform()

// Written for this app, in android/app/src/main/java/.../
const FileOpener = registerPlugin('FileOpener')
const FileSaver = registerPlugin('FileSaver')
const ShareTarget = registerPlugin('ShareTarget')

export function initNative() {
  if (!isNative) return
  App.addListener('backButton', () => { if (!goBack()) App.minimizeApp() })
}

// Status and navigation bar icons follow the app's theme, not the phone's.
export function setBarsTheme(theme) {
  if (isNative) SystemBars.setStyle({ style: theme === 'dark' ? SystemBarsStyle.Dark : SystemBarsStyle.Light })
}

const toBase64 = (blob) => new Promise((resolve, reject) => {
  const reader = new FileReader()
  reader.onload = () => resolve(reader.result.slice(reader.result.indexOf(',') + 1))
  reader.onerror = () => reject(reader.error)
  reader.readAsDataURL(blob)
})

const OPENED = 'opened'
const CHUNK = 3 * 1024 * 1024 // a multiple of 3, so the base64 pieces join without padding

// Android apps can't read this app's database, so they are given a copy in the cache.
async function copyToCache(blob, name) {
  await Filesystem.rmdir({ path: OPENED, directory: Directory.Cache, recursive: true }).catch(() => {}) // the previous copy
  const file = { path: `${OPENED}/${name.replace(/[\\/:*?"<>|%#\u0000-\u001f]/g, '_')}`, directory: Directory.Cache }
  const { uri } = await Filesystem.writeFile({ ...file, data: await toBase64(blob.slice(0, CHUNK)), recursive: true })
  for (let at = CHUNK; at < blob.size; at += CHUNK) {
    await Filesystem.appendFile({ ...file, data: await toBase64(blob.slice(at, at + CHUNK)) })
  }
  return uri
}

export async function openBlobInApp(blob, { name, mime }) {
  await FileOpener.open({ uri: await copyToCache(blob, name), mime })
}

// Saves a file outside the app: Android asks where, a browser downloads it. Returns false when the person cancels.
export async function saveFile(blob, name) {
  if (isNative) {
    const { saved } = await FileSaver.save({ uri: await copyToCache(blob, name), name, mime: blob.type })
    Filesystem.rmdir({ path: OPENED, directory: Directory.Cache, recursive: true }).catch(() => {})
    return saved
  }
  const url = URL.createObjectURL(blob)
  Object.assign(document.createElement('a'), { href: url, download: name }).click()
  setTimeout(() => URL.revokeObjectURL(url), 60000)
  return true
}

// Calls `onShare({ title, text, files, failed })` for what other apps share, including what started this app.
export function listenForShares(onShare) {
  if (!isNative) return () => {}
  const take = async () => {
    try {
      const share = await ShareTarget.take()
      if (!share?.files) return
      const files = []
      for (const { path, name, mime } of share.files) {
        const blob = await (await fetch(Capacitor.convertFileSrc(path))).blob()
        files.push(new File([blob], name, { type: mime || blob.type }))
      }
      await onShare({ title: share.title || '', text: share.text || '', files, failed: share.failed })
      if (files.length) await ShareTarget.done()
    } catch (e) { console.error('share failed', e) }
  }
  const listener = ShareTarget.addListener('shared', take)
  take()
  return () => { listener.then((l) => l.remove()) }
}
