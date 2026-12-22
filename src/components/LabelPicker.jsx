import { useState } from 'react'
import Icon from './Icon.jsx'
import { labelColor } from '../meta.js'
import { normalize } from '../search.js'

export default function LabelPicker({ labels, selected, onChange, onCreate, t }) {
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
    <div className="label-picker" onClick={(e) => e.stopPropagation()}>
      <div className="label-picker-title">{t.addLabel}</div>
      <input autoFocus value={filter} onChange={(e) => setFilter(e.target.value)} placeholder={t.labelName} dir="auto"
        onKeyDown={(e) => { if (e.key === 'Enter' && f && !exact) create() }} />
      <div className="label-picker-list">
        {shown.map((l) => (
          <label key={l.id} className="check-row">
            <input type="checkbox" checked={selected.includes(l.id)} onChange={() => toggle(l.id)} />
            <span className="dot" style={{ background: labelColor(l) }} />
            <span dir="auto">{l.name}</span>
          </label>
        ))}
      </div>
      {f && !exact && (
        <button className="create-label" onClick={create}><Icon name="plus" size={18} /> <span dir="auto">“{f}”</span></button>
      )}
    </div>
  )
}
