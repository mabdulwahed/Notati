import { useEffect, useRef } from 'react'
import { createPortal } from 'react-dom'
import Icon from './Icon.jsx'
import { useBack } from '../back.js'

// Escape closes this layer only, not the note behind it.
export function useEscape(onClose) {
  const ref = useRef(onClose)
  ref.current = onClose
  useEffect(() => {
    const onKey = (e) => { if (e.key === 'Escape') { e.stopPropagation(); ref.current() } }
    addEventListener('keydown', onKey, true)
    return () => removeEventListener('keydown', onKey, true)
  }, [])
}

// Every menu and choice opens in one of these: it rises from the bottom on phones and is a small dialog on larger screens.
// `rows` are { icon, label, onClick, danger, disabled, stay }, where `stay` keeps the menu open. Anything else goes in `children`.
// `mark` is drawn before the title.
export default function Sheet({ label, title, mark, note, rows = [], onClose, children }) {
  const openedAt = useRef(Date.now())
  useBack(true, onClose)
  useEscape(onClose)
  // Placed beside the page's columns, not inside one, so that it covers all of them.
  return createPortal(
    // The finger that opened the menu may still be lifting, so ignore the backdrop for a moment.
    <div className="modal-backdrop sheet" onClick={(e) => e.stopPropagation()}
      onMouseDown={(e) => { e.stopPropagation(); if (e.target === e.currentTarget && Date.now() - openedAt.current > 500) onClose() }}>
      <div className="dialog item-dialog" role="dialog" aria-modal="true" aria-label={label || title}>
        {title && <h2>{mark}<bdi>{title}</bdi></h2>}
        {note && <p className="menu-note">{note}</p>}
        {rows.map((r) => (
          <button key={r.label} type="button" className={`menu-row ${r.danger ? 'danger' : ''}`} disabled={r.disabled}
            onClick={() => { if (!r.stay) onClose(); r.onClick() }}><Icon name={r.icon} size={22} /> {r.label}</button>
        ))}
        {children}
      </div>
    </div>, document.querySelector('.app'))
}

// A list to pick one thing from. `options` are { key, name, icon, mark, depth }, where `mark` is drawn in place of an icon.
export function ChoiceSheet({ title, options, value, onChange, onClose }) {
  return (
    <Sheet title={title} onClose={onClose}>
      <div className="choice-list" role="listbox" aria-label={title}>
        {options.map((o) => (
          <button key={o.key ?? 'none'} type="button" role="option" aria-selected={value === o.key} className={`picker-row ${value === o.key ? 'selected' : ''}`}
            style={{ '--depth': o.depth || 0 }} onClick={() => { onClose(); onChange(o.key) }}>
            {(o.mark || o.icon) && <span className="picker-mark">{o.mark || <Icon name={o.icon} />}</span>}
            <span className="picker-name"><bdi>{o.name}</bdi></span>
            {value === o.key && <Icon name="check" size={20} />}
          </button>
        ))}
      </div>
    </Sheet>
  )
}
