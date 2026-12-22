// Web addresses in plain text: finding them, opening them, and turning shared text into a note's HTML.
const escape = (s) => s.replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c])

const URL_PATTERN = /(?:https?:\/\/|\bwww\.)[^\s<>"]+/gi
const TRAILING = /[.,;:!?،؛؟)\]}»'”]+$/ // punctuation after an address, not part of it

// [{ start, end, url }] in order.
export function findLinks(text) {
  const links = []
  for (const m of text.matchAll(URL_PATTERN)) {
    const shown = m[0].replace(TRAILING, (end) => (end.startsWith(')') && m[0].includes('(') ? ')' : ''))
    const url = /^www\./i.test(shown) ? `https://${shown}` : shown
    if (URL.canParse(url) && new URL(url).hostname.includes('.')) links.push({ start: m.index, end: m.index + shown.length, url })
  }
  return links
}

// The text in pieces: { text } or { text, url }.
export function splitLinks(text) {
  const parts = []
  let at = 0
  for (const { start, end, url } of findLinks(text)) {
    if (start > at) parts.push({ text: text.slice(at, start) })
    parts.push({ text: text.slice(start, end), url })
    at = end
  }
  if (at < text.length) parts.push({ text: text.slice(at) })
  return parts
}

const lineToHtml = (line) => splitLinks(line).map((p) => (p.url ? `<a href="${escape(p.url)}">${escape(p.text)}</a>` : escape(p.text))).join('')
export const textToHtml = (text) => text.trim().split(/\r?\n/).map((line) => `<p>${lineToHtml(line)}</p>`).join('')

// An address as someone types it: "example.com" and "me@example.com" work too.
export function toUrl(text) {
  const s = text.trim()
  if (/^(https?:\/\/|mailto:|tel:)/i.test(s)) return s
  return /^[^\s/@]+@[^\s/@]+$/.test(s) ? `mailto:${s}` : `https://${s}`
}

// Opens in a new tab, or on Android in the browser or the app that handles the address.
export function openLink(url) {
  if (!URL.canParse(url) || !['http:', 'https:', 'mailto:', 'tel:'].includes(new URL(url).protocol)) return
  // The Android app never leaves its own page: Capacitor hands any other address to the system.
  if (globalThis.Capacitor?.isNativePlatform?.()) window.location.href = url
  else window.open(url, '_blank', 'noopener')
}
