// Turns text shared from another app into a note's HTML: one paragraph per line, with web addresses as links.
const escape = (s) => s.replace(/[&<>"]/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;' })[c])

const URL_PATTERN = /https?:\/\/[^\s<>"]+/g

function linkLine(line) {
  let html = ''
  let at = 0
  for (const m of line.matchAll(URL_PATTERN)) {
    const url = m[0].replace(/[.,;:!?،؛؟)\]}»'”]+$/, (end) => (end.startsWith(')') && m[0].includes('(') ? ')' : '')) // punctuation after the address
    html += `${escape(line.slice(at, m.index))}<a href="${escape(url)}">${escape(url)}</a>`
    at = m.index + url.length
  }
  return html + escape(line.slice(at))
}

export const textToHtml = (text) => text.trim().split(/\r?\n/).map((line) => `<p>${linkLine(line)}</p>`).join('')
