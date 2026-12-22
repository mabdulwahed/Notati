import { useState } from 'react'
import Icon from './Icon.jsx'
import { FOLDER_ICONS, LABEL_COLORS, folderIcon, labelColor } from '../meta.js'

// Create, rename, restyle and delete named items: folders (with an icon) and labels (with a colour).
export default function NamesDialog({ kind, items, title, createPlaceholder, deleteConfirm, t, onClose, onCreate, onUpdate, onDelete }) {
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
          <span className="style-btn static"><Icon name="plus" /></span>
          <input autoFocus value={name} onChange={(e) => setName(e.target.value)} placeholder={createPlaceholder} dir="auto"
            onKeyDown={(e) => e.key === 'Enter' && create()} />
          <button className="icon-btn small" onClick={create} disabled={!name.trim() || exists(name)} aria-label={t.done}><Icon name="check" size={18} /></button>
        </div>
        {items.map((l) => (
          <Row key={l.id} kind={kind} item={l} t={t} onUpdate={onUpdate} exists={exists}
            onDelete={() => confirm(deleteConfirm) && onDelete(l.id)} />
        ))}
        <div className="dialog-foot"><button className="text-btn" onClick={onClose}>{t.done}</button></div>
      </div>
    </div>
  )
}

function Row({ kind, item, t, onUpdate, onDelete, exists }) {
  const [value, setValue] = useState(item.name)
  const [picking, setPicking] = useState(false)
  const commit = () => {
    const v = value.trim()
    if (v && v !== item.name && !exists(v)) onUpdate(item.id, { name: v })
    else setValue(item.name)
  }
  const styleLabel = kind === 'folder' ? t.changeIcon : t.changeColor

  return (
    <div className="names-item">
      <div className="label-row">
        <button className={`style-btn ${picking ? 'open' : ''}`} onClick={() => setPicking((p) => !p)} title={styleLabel} aria-label={styleLabel}
          style={kind === 'label' ? { color: labelColor(item) } : undefined}>
          {kind === 'folder' ? <Icon name={folderIcon(item)} /> : <span className="color-dot" />}
        </button>
        <input value={value} onChange={(e) => setValue(e.target.value)} onBlur={commit} dir="auto"
          onKeyDown={(e) => e.key === 'Enter' && e.currentTarget.blur()} aria-label={t.rename} />
        <button className="icon-btn small" onClick={onDelete} title={t.delete} aria-label={t.delete}>
          <Icon name="trash" size={18} />
        </button>
      </div>
      {picking && kind === 'folder' && (
        <div className="icon-grid" role="radiogroup" aria-label={styleLabel}>
          {FOLDER_ICONS.map((ic) => (
            <button key={ic} role="radio" aria-checked={folderIcon(item) === ic} className={folderIcon(item) === ic ? 'selected' : ''}
              onClick={() => { onUpdate(item.id, { icon: ic }); setPicking(false) }} aria-label={ic}>
              <Icon name={ic} size={20} />
            </button>
          ))}
        </div>
      )}
      {picking && kind === 'label' && (
        <div className="label-colors" role="radiogroup" aria-label={styleLabel}>
          {Object.entries(LABEL_COLORS).map(([c, hex]) => (
            <button key={c} role="radio" aria-checked={(item.color || 'gray') === c} title={t.labelColors[c]} aria-label={t.labelColors[c]}
              className={(item.color || 'gray') === c ? 'selected' : ''} style={{ background: hex }}
              onClick={() => { onUpdate(item.id, { color: c }); setPicking(false) }}>
              {(item.color || 'gray') === c && <Icon name="check" size={14} />}
            </button>
          ))}
        </div>
      )}
    </div>
  )
}
