import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import { createPortal } from 'react-dom'
import Icon from './Icon.jsx'
import { labelColor } from '../meta.js'
import { normalize } from '../search.js'
import { useBack } from '../back.js'

const GAP = 6
const EDGE = 8 // from the sides of the screen

// The small list beside the cursor while #… is typed. `typed` is { query, box, apply } and `box()` says where the # is now.
export default function LabelSuggest({ typed, labels, onPick, onClose, t }) {
  const { query, box } = typed
  const wanted = normalize(query)
  const starts = (l) => normalize(l.name).startsWith(wanted)
  const shown = labels.filter((l) => normalize(l.name).includes(wanted)).sort((a, b) => starts(b) - starts(a))
  const rows = query && !labels.some((l) => l.name.toLowerCase() === query.toLowerCase()) ? [...shown, null] : shown // null makes a new one
  const first = shown.length ? 0 : -1 // Enter alone never makes a new label
  const [active, setActive] = useState(first)
  useEffect(() => setActive(first), [query, first])
  const list = useRef()
  useBack(rows.length > 0, onClose)

  // Under the line, or above it where there is no room below.
  const place = () => {
    const el = list.current
    if (!el) return
    const at = box()
    const height = visualViewport?.height ?? innerHeight
    const below = height - at.bottom - GAP
    const fits = below >= Math.min(el.scrollHeight, 220) || below > at.top
    const rtl = document.documentElement.dir === 'rtl'
    el.style.maxHeight = `${Math.min(260, Math.max(96, (fits ? below : at.top - GAP) - EDGE))}px`
    el.style.top = fits ? `${at.bottom + GAP}px` : `${Math.max(EDGE, at.top - GAP - el.offsetHeight)}px`
    const left = rtl ? at.right - el.offsetWidth : at.left
    el.style.left = `${Math.max(EDGE, Math.min(left, innerWidth - el.offsetWidth - EDGE))}px`
  }
  useLayoutEffect(place)
  useEffect(() => {
    const again = () => place()
    addEventListener('scroll', again, true)
    visualViewport?.addEventListener('resize', again)
    return () => { removeEventListener('scroll', again, true); visualViewport?.removeEventListener('resize', again) }
  })

  // The text keeps the keyboard, so its keys are taken before they reach it.
  const onKey = useRef()
  onKey.current = (e) => {
    if (!rows.length || e.isComposing) return
    const step = { ArrowDown: 1, ArrowUp: -1 }[e.key]
    if (step) setActive((i) => (i + step + rows.length) % rows.length)
    else if ((e.key === 'Enter' || e.key === 'Tab') && rows[active] !== undefined) onPick(rows[active])
    else if (e.key === 'Escape') onClose()
    else return
    e.preventDefault()
    e.stopPropagation()
  }
  useEffect(() => {
    const listen = (e) => onKey.current(e)
    addEventListener('keydown', listen, true)
    return () => removeEventListener('keydown', listen, true)
  }, [])
  useEffect(() => { list.current?.children[active]?.scrollIntoView({ block: 'nearest' }) }, [active])

  if (!rows.length) return null
  return createPortal(
    <div ref={list} className="label-suggest" role="listbox" aria-label={t.labels} onMouseDown={(e) => e.preventDefault()}>
      {rows.map((l, i) => (
        <button key={l?.id ?? 'new'} type="button" role="option" aria-selected={i === active} className={i === active ? 'active' : ''} onClick={() => onPick(l)}>
          {l ? <span className="hash" style={{ color: labelColor(l) }}>#</span> : <Icon name="plus" size={18} />}
          <span className="picker-name">{l ? <bdi>{l.name}</bdi> : <>{t.createLabel}: <bdi>{query}</bdi></>}</span>
        </button>
      ))}
    </div>, document.querySelector('.app'))
}
