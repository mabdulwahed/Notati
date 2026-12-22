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

const unescape = (s) => s.replace(/&(amp|lt|gt|quot|nbsp|#39);/g, (_, name) => ({ amp: '&', lt: '<', gt: '>', quot: '"', nbsp: ' ', '#39': "'" })[name])

// The web addresses in a note's title and text, once each and in order: [{ key, url }]. Code is left out, as it is not tappable.
const known = new WeakMap() // notes are replaced, not changed, when they are edited
export function noteLinks(note) {
  if (known.has(note)) return known.get(note)
  const html = (note.body || '')
    .replace(/<(pre|code)\b.*?<\/\1>/gs, ' ')
    .replace(/<a\b[^>]*?\bhref="([^"]*)".*?<\/a>/gs, ' $1 ') // where it leads, whatever its text says
    .replace(/<\/?(?:p|div|li|ul|ol|h\d|blockquote|br|hr|label)\b[^>]*>/g, ' ')
    .replace(/<[^>]*>/g, '')
  const byKey = new Map()
  for (const { url } of findLinks(`${note.title} ${unescape(html)}`)) {
    const key = linkKey(url)
    if (!byKey.has(key)) byKey.set(key, { key, url })
  }
  const links = [...byKey.values()]
  known.set(note, links)
  return links
}
// The same page with http and https, or with and without a place in it, needs one preview.
export const linkKey = (url) => { const u = new URL(url); u.protocol = 'https:'; u.hash = ''; return u.href }

// A note's HTML without the places where only the address of `key` is written, for a card that shows it as a preview.
export function withoutLink(html, key) {
  const { body } = new DOMParser().parseFromString(html, 'text/html')
  const texts = document.createTreeWalker(body, NodeFilter.SHOW_TEXT)
  const found = []
  while (texts.nextNode()) if (!texts.currentNode.parentElement.closest('pre, code')) found.push(texts.currentNode)
  for (const node of found) {
    const parts = splitLinks(node.data)
    if (!parts.some((p) => p.url && linkKey(p.url) === key)) continue
    const block = node.parentElement.closest('p, li, h1, h2, blockquote')
    node.data = parts.filter((p) => !p.url || linkKey(p.url) !== key).map((p) => p.text).join('')
    if (block && !block.textContent.trim() && !block.querySelector('[data-attachment]')) block.remove()
  }
  return body.innerHTML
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
