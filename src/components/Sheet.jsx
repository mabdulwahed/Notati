import { useEffect, useRef } from 'react'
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

// A menu that rises from the bottom on phones and is a small dialog on larger screens.
// `rows` are { icon, label, onClick, danger, disabled, stay }, where `stay` keeps the menu open.
export default function Sheet({ label, title, note, rows, onClose }) {
  const openedAt = useRef(Date.now())
  useBack(true, onClose)
  useEscape(onClose)
  return (
    // The finger that opened the menu may still be lifting, so ignore the backdrop for a moment.
    <div className="modal-backdrop sheet" onClick={(e) => e.stopPropagation()}
      onMouseDown={(e) => e.target === e.currentTarget && Date.now() - openedAt.current > 500 && onClose()}>
      <div className="dialog item-dialog" role="dialog" aria-modal="true" aria-label={label || title}>
        {title && <h2><bdi>{title}</bdi></h2>}
        {note && <p className="menu-note">{note}</p>}
        {rows.map((r) => (
          <button key={r.label} type="button" className={`menu-row ${r.danger ? 'danger' : ''}`} disabled={r.disabled}
            onClick={() => { if (!r.stay) onClose(); r.onClick() }}><Icon name={r.icon} size={22} /> {r.label}</button>
        ))}
      </div>
    </div>
  )
}
