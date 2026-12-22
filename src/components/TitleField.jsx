import { useLayoutEffect, useRef, useState } from 'react'
import { useLongPress } from '../longPress.js'
import { openLink, splitLinks } from '../links.js'

// The note's title. A field can't hold links, so a title with an address is shown as text until it is edited:
// a tap on the address opens it, and a tap beside it or a long press edits the title.
export default function TitleField({ value, onChange, placeholder, readOnly, autoFocus }) {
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
      onChange={(e) => onChange(e.target.value.replace(/\s*\n\s*/g, ' '))} placeholder={placeholder} dir="auto"
      readOnly={readOnly} autoFocus={autoFocus || editing} onFocus={() => setEditing(true)} onBlur={() => setEditing(false)} />
  )
}
