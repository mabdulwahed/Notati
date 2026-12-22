// What the Android app needs beyond the web version. Everything here does nothing in a browser.
import { Capacitor, SystemBars, SystemBarsStyle, registerPlugin } from '@capacitor/core'
import { App } from '@capacitor/app'
import { Directory, Filesystem } from '@capacitor/filesystem'
import { goBack } from './back.js'

export const isNative = Capacitor.isNativePlatform()

const FileOpener = registerPlugin('FileOpener') // android/app/src/main/java/.../FileOpenerPlugin.java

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

// Android apps can't read this app's database, so copy the file to the cache and hand that copy to a viewer.
export async function openBlobInApp(blob, { name, mime }) {
  await Filesystem.rmdir({ path: OPENED, directory: Directory.Cache, recursive: true }).catch(() => {}) // the previous copy
  const file = { path: `${OPENED}/${name.replace(/[\\/:*?"<>|%#\u0000-\u001f]/g, '_')}`, directory: Directory.Cache }
  const { uri } = await Filesystem.writeFile({ ...file, data: await toBase64(blob.slice(0, CHUNK)), recursive: true })
  for (let at = CHUNK; at < blob.size; at += CHUNK) {
    await Filesystem.appendFile({ ...file, data: await toBase64(blob.slice(at, at + CHUNK)) })
  }
  await FileOpener.open({ uri, mime })
}
