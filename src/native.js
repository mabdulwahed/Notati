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
const TempFiles = registerPlugin('TempFiles')
const Touch = registerPlugin('Touch')
const WebPage = registerPlugin('WebPage')

export function initNative() {
  if (!isNative) return
  App.addListener('backButton', () => { if (!goBack()) App.minimizeApp() })
}

// Status and navigation bar icons follow the app's theme, not the phone's.
export function setBarsTheme(theme) {
  if (isNative) SystemBars.setStyle({ style: theme === 'dark' ? SystemBarsStyle.Dark : SystemBarsStyle.Light })
}

export const vibrateLongPress = () => { if (isNative) Touch.longPress().catch((e) => console.warn('vibration failed', e)) }

const toBase64 = (blob) => new Promise((resolve, reject) => {
  const reader = new FileReader()
  reader.onload = () => resolve(reader.result.slice(reader.result.indexOf(',') + 1))
  reader.onerror = () => reject(reader.error)
  reader.readAsDataURL(blob)
})

const OPENED = 'opened'
const CHUNK = 3 * 1024 * 1024 // a multiple of 3, so the base64 pieces join without padding

const LONGEST = 80 // Android allows 255 bytes, and a letter can take three
function safeName(name) {
  const clean = name.replace(/[\\/:*?"<>|%#\u0000-\u001f]/g, '_').replace(/^\.+/, '_') || 'file'
  if (clean.length <= LONGEST) return clean
  const end = clean.match(/\.[^.]{1,8}$/)?.[0] || ''
  return clean.slice(0, LONGEST - end.length) + end
}

// Android apps can't read this app's database, so they are given a copy in the cache.
async function copyToCache(blob, name) {
  await Filesystem.rmdir({ path: OPENED, directory: Directory.Cache, recursive: true }).catch(() => {}) // the previous copy
  const file = { path: `${OPENED}/${safeName(name)}`, directory: Directory.Cache }
  const { uri } = await Filesystem.writeFile({ ...file, data: await toBase64(blob.slice(0, CHUNK)), recursive: true })
  for (let at = CHUNK; at < blob.size; at += CHUNK) {
    await Filesystem.appendFile({ ...file, data: await toBase64(blob.slice(at, at + CHUNK)) })
  }
  return uri
}

export async function openBlobInApp(blob, { name, mime }) {
  await FileOpener.open({ uri: await copyToCache(blob, name), mime })
}
export const openUriInApp = (uri, { mime }) => FileOpener.open({ uri, mime })

// A large file kept for a day at most in the app's cache, straight from the network and never whole in memory.
// Resolves with its file: address. Rejects with code NO_SPACE, CANCELLED or FAILED.
export async function tempFile({ id, name, size }, getUrl, onProgress) {
  const file = { id, name: safeName(name), size }
  const found = await TempFiles.find(file)
  if (found?.uri) return found.uri
  const listener = await TempFiles.addListener('progress', (p) => { if (p.id === id) onProgress(p.done) })
  try {
    return (await TempFiles.download({ ...file, url: await getUrl() })).uri
  } finally { listener.remove() }
}
export const cancelTempFile = (id) => TempFiles.cancel({ id })
export const uriForPage = (uri) => Capacitor.convertFileSrc(uri)

// The files in the app's cache folder that were copied there to be opened. A page in a browser has none.
const CACHED = ['onedrive', OPENED] // the first belongs to TempFiles.java
async function folderSize(path) {
  const { files } = await Filesystem.readdir({ path, directory: Directory.Cache }).catch(() => ({ files: [] })) // not made yet
  const sizes = await Promise.all(files.map((f) => (f.type === 'directory' ? folderSize(`${path}/${f.name}`) : f.size)))
  return sizes.reduce((sum, n) => sum + n, 0)
}
export const cacheFolderSize = async () => (isNative ? (await Promise.all(CACHED.map(folderSize))).reduce((a, b) => a + b) : 0)
export const clearCacheFolder = async () => {
  if (isNative) for (const path of CACHED) await Filesystem.rmdir({ path, directory: Directory.Cache, recursive: true }).catch(() => {}) // not made yet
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

// Web pages, only on Android: a browser does not let one site read another.
const heads = new Map() // a shared address is asked for twice within seconds, for the note's title and for its card
function pageHead(url) {
  if (!heads.has(url)) {
    heads.set(url, WebPage.head({ url }))
    setTimeout(() => heads.delete(url), 30_000)
  }
  return heads.get(url)
}

// The title, or '' when it can't be had.
export async function pageTitle(url) {
  if (!isNative) return ''
  try {
    const { html } = await pageHead(url) || {}
    return html ? titleOf(parse(html)) : ''
  } catch (e) { console.warn('page title failed', e); return '' }
}

// { title, image } for the card of a link, both '' for an address that is not a web page. Rejects when it is worth trying again.
export async function pagePreview(url) {
  const { html, url: base } = await pageHead(url) || {}
  if (!html) return { title: '', image: '' }
  const doc = parse(html)
  const source = imageOf(doc)
  const { image = '' } = source && URL.canParse(source, base) ? await WebPage.picture({ url: new URL(source, base).href }).catch(() => ({})) || {} : {}
  return { title: titleOf(doc), image }
}

const parse = (html) => new DOMParser().parseFromString(html, 'text/html')
const metaOf = (doc, name) => doc.querySelector(`meta[property="${name}"], meta[name="${name}"]`)?.content.trim()
const titleOf = (doc) => (metaOf(doc, 'og:title') || doc.querySelector('title')?.textContent || '').replace(/\s+/g, ' ').trim()
const imageOf = (doc) => metaOf(doc, 'og:image') || metaOf(doc, 'twitter:image') || doc.querySelector('link[rel="image_src"]')?.getAttribute('href')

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
