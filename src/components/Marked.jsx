import { findRanges } from '../search.js'

// Text with the searched words marked.
export default function Marked({ text, words }) {
  const ranges = words?.length ? findRanges(text, words) : []
  if (!ranges.length) return text
  const out = []
  let at = 0
  for (const [from, to] of ranges) {
    if (from > at) out.push(text.slice(at, from))
    out.push(<mark key={from} className="found">{text.slice(from, to)}</mark>)
    at = to
  }
  return [...out, text.slice(at)]
}
