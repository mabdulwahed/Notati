import { useState } from 'react'
import Icon from './Icon.jsx'

export default function LabelsDialog({ labels, t, onClose, onCreate, onRename, onDelete }) {
  const [name, setName] = useState('')
  const exists = (n) => labels.some((l) => l.name.toLowerCase() === n.trim().toLowerCase())
  const create = () => {
    if (name.trim() && !exists(name)) { onCreate(name.trim()); setName('') }
  }

  return (
    <div className="modal-backdrop" onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div className="dialog" role="dialog" aria-modal="true">
        <h2>{t.editLabels}</h2>
        <div className="label-row">
          <Icon name="plus" />
          <input autoFocus value={name} onChange={(e) => setName(e.target.value)} placeholder={t.createLabel} dir="auto"
            onKeyDown={(e) => e.key === 'Enter' && create()} />
          <button className="icon-btn small" onClick={create} disabled={!name.trim() || exists(name)} aria-label={t.done}><Icon name="check" size={18} /></button>
        </div>
        {labels.map((l) => <LabelRow key={l.id} label={l} t={t} onRename={onRename} onDelete={onDelete} exists={exists} />)}
        <div className="dialog-foot"><button className="text-btn" onClick={onClose}>{t.done}</button></div>
      </div>
    </div>
  )
}

function LabelRow({ label, t, onRename, onDelete, exists }) {
  const [value, setValue] = useState(label.name)
  const commit = () => {
    const v = value.trim()
    if (v && v !== label.name && !exists(v)) onRename(label.id, v)
    else setValue(label.name)
  }
  return (
    <div className="label-row">
      <button className="icon-btn small" onClick={() => confirm(t.deleteLabelConfirm) && onDelete(label.id)} title={t.delete} aria-label={t.delete}>
        <Icon name="trash" size={18} />
      </button>
      <input value={value} onChange={(e) => setValue(e.target.value)} onBlur={commit} dir="auto"
        onKeyDown={(e) => e.key === 'Enter' && e.currentTarget.blur()} aria-label={t.rename} />
      <Icon name="edit" size={18} />
    </div>
  )
}
