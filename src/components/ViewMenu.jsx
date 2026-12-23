import { useEffect, useRef, useState } from 'react'
import Icon from './Icon.jsx'
import { useBack } from '../back.js'

// One button above the notes for how the list looks. It opens every group.
// `groups` are { label, options, value, onChange }. With `iconOnly` it is a round button in the bottom bar.
export default function ViewMenu({ icon, label, groups, iconOnly }) {
  const [open, setOpen] = useState(false)
  const root = useRef()
  useBack(open, () => setOpen(false))
  useEffect(() => {
    if (!open) return
    const close = (e) => { if (!root.current.contains(e.target)) setOpen(false) }
    addEventListener('click', close)
    return () => removeEventListener('click', close)
  }, [open])
  const current = groups[0].options[groups[0].value]

  return (
    <div className="sort-wrap" ref={root}>
      <button className={iconOnly ? 'icon-btn' : 'sort-btn'} title={label} aria-label={`${label}: ${current}`} aria-expanded={open}
        onClick={() => setOpen((o) => !o)}>
        <Icon name={icon} size={iconOnly ? 24 : 20} />
      </button>
      {open && (
        <div className="popover sort-menu" role="menu" onMouseLeave={() => setOpen(false)}>
          {groups.map((g) => (
            <div key={g.label} role="group" aria-label={g.label}>
              <div className="menu-title">{g.label}</div>
              {Object.entries(g.options).map(([k, name]) => (
                <button key={k} role="menuitemradio" aria-checked={g.value === k} className={`picker-row ${g.value === k ? 'selected' : ''}`}
                  onClick={() => { g.onChange(k); setOpen(false) }}>
                  <span>{name}</span>{g.value === k && <Icon name="check" size={16} />}
                </button>
              ))}
            </div>
          ))}
        </div>
      )}
    </div>
  )
}
