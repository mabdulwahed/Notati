import { useLayoutEffect, useRef, useState } from 'react'
import { useLongPress } from '../longPress.js'
import { openLink, splitLinks } from '../links.js'
import { typedLabel } from './LabelTyping.js'
import { directionOf } from '../direction.js'

// Where a letter of a text field is on the screen, measured on a copy of the field.
function letterBox(field, index) {
  const copy = document.createElement('div')
  const { direction, font, letterSpacing, lineHeight, padding, textAlign, overflowWrap } = getComputedStyle(field)
  const box = field.getBoundingClientRect()
  Object.assign(copy.style, { position: 'fixed', visibility: 'hidden', boxSizing: 'border-box', whiteSpace: 'pre-wrap', left: `${box.left}px`, top: `${box.top}px`, width: `${box.width}px`,
    direction, font, letterSpacing, lineHeight, padding, textAlign, overflowWrap })
  copy.textContent = field.value
  document.body.append(copy)
  const range = document.createRange()
  range.setStart(copy.firstChild, index)
  range.setEnd(copy.firstChild, index + 1)
  const at = range.getBoundingClientRect()
  copy.remove()
  return at
}

// The note's title. A field can't hold links, so a title with an address is shown as text until it is edited:
// a tap on the address opens it, and a tap beside it or a long press edits the title.
export default function TitleField({ value, onChange, placeholder, readOnly, autoFocus, onLabelTyped }) {
  const [editing, setEditing] = useState(false)
  const parts = splitLinks(value)
  const edit = () => { if (!readOnly) setEditing(true) }
  const press = useLongPress(edit, edit)
  const field = useRef(null)
  // As tall as the title, which can take several lines.
  useLayoutEffect(() => {
    const el = field.current
    if (!el) return
    const fit = () => { el.style.height = 'auto'; el.style.height = `${el.scrollHeight}px` }
    fit()
    let width = el.offsetWidth
    const resized = new ResizeObserver(() => { if (el.offsetWidth !== width) { width = el.offsetWidth; fit() } })
    resized.observe(el)
    return () => resized.disconnect()
  })
  const clean = (text) => text.replace(/\s*\n\s*/g, ' ')
  const change = (e) => {
    const el = e.target
    onChange(clean(el.value))
    const typed = typedLabel(el.value.slice(0, el.selectionStart))
    onLabelTyped(typed && {
      query: typed.query,
      box: () => letterBox(el, typed.start),
      apply: (name) => {
        el.setRangeText(`#${name} `, typed.start, el.selectionStart, 'end')
        onChange(clean(el.value))
      },
    })
  }
  const toText = (e) => {
    if (e.key !== 'Enter' || e.nativeEvent.isComposing) return
    e.preventDefault()
    e.target.closest('.editor')?.querySelector('.rich-content')?.focus()
  }
  if (!editing && parts.some((p) => p.url)) {
    return (
      <div className="editor-title with-links" dir="auto" {...press}>
        {parts.map((p, i) => (p.url
          ? <a key={i} href={p.url} onClick={(e) => { e.preventDefault(); e.stopPropagation(); openLink(p.url) }}>{p.text}</a>
          : <span key={i}>{p.text}</span>))}
      </div>
    )
  }
  return (
    <textarea ref={field} className="editor-title" rows={1} enterKeyHint="next" value={value} onKeyDown={toText}
      onChange={change} placeholder={placeholder} dir={directionOf(value) || document.documentElement.dir}
      readOnly={readOnly} autoFocus={autoFocus || editing} onFocus={() => setEditing(true)} onBlur={() => { setEditing(false); onLabelTyped(null) }} />
  )
}
