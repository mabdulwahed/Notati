import { useState } from 'react'
import Icon from './Icon.jsx'

// Create, rename and delete named items: used for both labels and folders.
export default function NamesDialog({ items, title, createPlaceholder, deleteConfirm, icon, t, onClose, onCreate, onRename, onDelete }) {
  const [name, setName] = useState('')
  const exists = (n) => items.some((l) => l.name.toLowerCase() === n.trim().toLowerCase())
  const create = () => {
    if (name.trim() && !exists(name)) { onCreate(name.trim()); setName('') }
  }

  return (
    <div className="modal-backdrop" onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div className="dialog" role="dialog" aria-modal="true" aria-label={title}>
        <h2>{title}</h2>
        <div className="label-row">
          <Icon name="plus" />
          <input autoFocus value={name} onChange={(e) => setName(e.target.value)} placeholder={createPlaceholder} dir="auto"
            onKeyDown={(e) => e.key === 'Enter' && create()} />
          <button className="icon-btn small" onClick={create} disabled={!name.trim() || exists(name)} aria-label={t.done}><Icon name="check" size={18} /></button>
        </div>
        {items.map((l) => (
          <Row key={l.id} item={l} icon={icon} t={t} onRename={onRename} exists={exists}
            onDelete={() => confirm(deleteConfirm) && onDelete(l.id)} />
        ))}
        <div className="dialog-foot"><button className="text-btn" onClick={onClose}>{t.done}</button></div>
      </div>
    </div>
  )
}

function Row({ item, icon, t, onRename, onDelete, exists }) {
  const [value, setValue] = useState(item.name)
  const commit = () => {
    const v = value.trim()
    if (v && v !== item.name && !exists(v)) onRename(item.id, v)
    else setValue(item.name)
  }
  return (
    <div className="label-row">
      <Icon name={icon} size={18} />
      <input value={value} onChange={(e) => setValue(e.target.value)} onBlur={commit} dir="auto"
        onKeyDown={(e) => e.key === 'Enter' && e.currentTarget.blur()} aria-label={t.rename} />
      <button className="icon-btn small" onClick={onDelete} title={t.delete} aria-label={t.delete}>
        <Icon name="trash" size={18} />
      </button>
    </div>
  )
}
