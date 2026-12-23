const day = (d) => new Date(d.getFullYear(), d.getMonth(), d.getDate())

// When a note was last changed, as short as it can be: the time today, then yesterday, the day of the week, and the date.
export function shortDate(iso, t, lang, now = new Date()) {
  const date = new Date(iso)
  const days = Math.round((day(now) - day(date)) / 864e5)
  if (days <= 0) return date.toLocaleTimeString(lang, { hour: 'numeric', minute: '2-digit' })
  if (days === 1) return t.yesterday
  if (days < 7) return date.toLocaleDateString(lang, { weekday: 'long' })
  return date.toLocaleDateString(lang, { day: 'numeric', month: 'short', ...(date.getFullYear() === now.getFullYear() ? {} : { year: 'numeric' }) })
}
