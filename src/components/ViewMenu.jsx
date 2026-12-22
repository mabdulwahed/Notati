import { useEffect, useRef, useState } from 'react'
import Icon from './Icon.jsx'
import { useBack } from '../back.js'

// A small button above the notes that shows the current choice and opens the others.
export default function ViewMenu({ icon, label, options, value, onChange }) {
  const [open, setOpen] = useState(false)
  const root = useRef()
  useBack(open, () => setOpen(false))
  useEffect(() => {
    if (!open) return
    const close = (e) => { if (!root.current.contains(e.target)) setOpen(false) }
    addEventListener('click', close)
    return () => removeEventListener('click', close)
  }, [open])

  return (
    <div className={`sort-wrap menu-${icon}`} ref={root}>
      <button className="sort-btn" title={label} aria-label={`${label}: ${options[value]}`} aria-expanded={open}
        onClick={() => setOpen((o) => !o)}>
        <Icon name={icon} size={18} /> {options[value]}
      </button>
      {open && (
        <div className="popover sort-menu" role="menu" onMouseLeave={() => setOpen(false)}>
          <div className="menu-title">{label}</div>
          {Object.entries(options).map(([k, name]) => (
            <button key={k} role="menuitemradio" aria-checked={value === k} className={`picker-row ${value === k ? 'selected' : ''}`}
              onClick={() => { onChange(k); setOpen(false) }}>
              <span>{name}</span>{value === k && <Icon name="check" size={16} />}
            </button>
          ))}
        </div>
      )}
    </div>
  )
}
