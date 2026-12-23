// Text as search compares it. Arabic is written in several ways for the same word, so these count as equal:
// أ إ آ ٱ = ا, ة = ه, ى = ي, ؤ = و, ئ = ي, with or without tashkeel or tatweel, and ٣ = 3. Latin accents and case are ignored too.
export const normalize = (s) => (s || '')
  .normalize('NFKD') // splits أ into ا and a hamza mark, é into e and an accent
  .replace(/[\p{M}\u0640\u200b-\u200f\u202a-\u202e\u2066-\u2069]/gu, '')
  .replace(/ٱ/g, 'ا').replace(/ة/g, 'ه').replace(/[ىی]/g, 'ي').replace(/ک/g, 'ك')
  .replace(/[٠-٩]/g, (d) => d.charCodeAt(0) - 0x660).replace(/[۰-۹]/g, (d) => d.charCodeAt(0) - 0x6f0)
  .toLowerCase()

export const searchWords = (query) => normalize(query).split(/\s+/).filter(Boolean)

// Normalising a long note takes time, so keep the result for as long as the note object lives. An edit makes a new object.
const cache = new WeakMap()

// The parts of a note each search scope looks in.
export function searchFields(note, names) {
  let own = cache.get(note)
  if (!own) {
    own = { text: normalize(`${note.title}\n${note.text}`), attachment: normalize(note.attachments.map((a) => a.name).join('\n')) }
    cache.set(note, own)
  }
  return { ...own, label: normalize(names.labels.join('\n')), folder: normalize(names.folder) }
}

// Every word has to appear, in any order and in any part.
export function matches(fields, words) {
  const where = Object.values(fields)
  return words.every((w) => where.some((f) => f.includes(w)))
}

// Where the words are in a text as it is written: [start, end] pairs in order, joined where they touch.
export function findRanges(text, words) {
  let plain = ''
  const starts = [] // for each letter of the normalised text, where the letter it came from starts
  let at = 0
  for (const ch of text) {
    const n = normalize(ch)
    for (let i = 0; i < n.length; i++) starts.push(at)
    plain += n
    at += ch.length
  }
  starts.push(text.length)
  const found = []
  for (const w of words) for (let i = plain.indexOf(w); i !== -1; i = plain.indexOf(w, i + w.length)) {
    const last = starts[i + w.length - 1]
    // A word that ends inside a joined letter, such as ﷲ, takes all of it.
    let end = i + w.length
    while (starts[end] === last) end++
    found.push([starts[i], end < starts.length ? starts[end] : text.length])
  }
  found.sort((a, b) => a[0] - b[0] || a[1] - b[1])
  const out = []
  for (const [from, to] of found) {
    const prev = out.at(-1)
    if (prev && from <= prev[1]) prev[1] = Math.max(prev[1], to)
    else out.push([from, to])
  }
  return out
}
