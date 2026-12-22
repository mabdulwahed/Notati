// Dates in the list of notes: the headings that group it, and the short date on each row.
const DAY = 864e5
const midnight = (d) => new Date(d.getFullYear(), d.getMonth(), d.getDate())
const daysAgo = (date, now) => Math.round((midnight(now) - midnight(date)) / DAY) // rounded, as a day can have 23 or 25 hours

function heading(date, now, t, lang) {
  const days = daysAgo(date, now)
  if (days <= 0) return ['today', t.today]
  if (days === 1) return ['yesterday', t.yesterday]
  if (days <= 7) return ['last7', t.last7]
  if (days <= 30) return ['last30', t.last30]
  const year = date.getFullYear()
  if (year === now.getFullYear()) return [`${year}-${date.getMonth()}`, date.toLocaleDateString(lang, { month: 'long' })]
  return [`${year}`, date.toLocaleDateString(lang, { year: 'numeric' })]
}

// `notes` are already sorted by `field`. Returns [{ key, title, notes }] in the same order.
export function groupByDate(notes, field, t, lang, now = new Date()) {
  const groups = []
  for (const note of notes) {
    const [key, title] = heading(new Date(note[field]), now, t, lang)
    if (groups.at(-1)?.key !== key) groups.push({ key, title, notes: [] })
    groups.at(-1).notes.push(note)
  }
  return groups
}

// The time for today, the day's name within a week, and the date before that.
export function shortDate(iso, lang, now = new Date()) {
  const date = new Date(iso)
  const days = daysAgo(date, now)
  if (days <= 0) return date.toLocaleTimeString(lang, { hour: 'numeric', minute: '2-digit' })
  if (days < 7) return date.toLocaleDateString(lang, { weekday: 'long' })
  return date.toLocaleDateString(lang, { day: 'numeric', month: 'numeric', year: 'numeric' })
}
