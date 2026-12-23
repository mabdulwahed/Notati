import { useState } from 'react'
import Sheet from './Sheet.jsx'
import Icon from './Icon.jsx'
import { labelColor } from '../meta.js'
import { normalize } from '../search.js'

export default function LabelPicker({ labels, selected, onChange, onCreate, onClose, t }) {
  const [filter, setFilter] = useState('')
  const f = filter.trim()
  const shown = labels.filter((l) => normalize(l.name).includes(normalize(f)))
  const exact = labels.some((l) => l.name.toLowerCase() === f.toLowerCase())

  const toggle = (id) => onChange(selected.includes(id) ? selected.filter((x) => x !== id) : [...selected, id])
  const create = async () => {
    const label = await onCreate(f)
    onChange([...selected, label.id])
    setFilter('')
  }

  return (
    <Sheet title={t.labels} onClose={onClose}>
      <input className="name-input" autoFocus={!labels.length || matchMedia('(hover: hover)').matches}  value={filter} onChange={(e) => setFilter(e.target.value)} placeholder={t.findLabel} aria-label={t.findLabel} dir="auto"
        onKeyDown={(e) => { if (e.key === 'Enter' && f && !exact) create() }} />
      <div className="label-picker-list">
        {shown.map((l) => (
          <label key={l.id} className="check-row">
            <input type="checkbox" checked={selected.includes(l.id)} onChange={() => toggle(l.id)} />
            <span className="dot" style={{ background: labelColor(l) }} />
            <span className="picker-name"><bdi>{l.name}</bdi></span>
          </label>
        ))}
      </div>
      {f && !exact && (
        <button className="create-label" onClick={create}><Icon name="plus" size={18} /> <span>{t.createLabel}: <bdi>{f}</bdi></span></button>
      )}
      <div className="dialog-foot"><button type="button" className="text-btn" onClick={onClose}>{t.done}</button></div>
    </Sheet>
  )
}
