import { useState } from 'react'
import { useLongPress } from '../longPress.js'
import { openLink, splitLinks } from '../links.js'

// The note's title. A field can't hold links, so a title with an address is shown as text until it is edited:
// a tap on the address opens it, and a tap beside it or a long press edits the title.
export default function TitleField({ value, onChange, placeholder, readOnly, autoFocus }) {
  const [editing, setEditing] = useState(false)
  const parts = splitLinks(value)
  const edit = () => { if (!readOnly) setEditing(true) }
  const press = useLongPress(edit, edit)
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
    <input className="editor-title" value={value} onChange={(e) => onChange(e.target.value)} placeholder={placeholder} dir="auto"
      readOnly={readOnly} autoFocus={autoFocus || editing} onFocus={() => setEditing(true)} onBlur={() => setEditing(false)} />
  )
}
