import { useState } from 'react'
import Icon from './Icon.jsx'
import { flattenTree } from '../folders.js'
import { FOLDER_ICONS, LABEL_COLORS, FOLDER_THEMES, folderIcon, labelColor, folderTheme } from '../meta.js'

// Create, rename, restyle and delete named items: folders (with an icon) and labels (with a colour).
export default function NamesDialog({ kind, items, title, createPlaceholder, deleteConfirm, t, onClose, onCreate, onUpdate, onDelete }) {
  const [name, setName] = useState('')
  // Names must be unique among siblings (folders) or overall (labels).
  const exists = (n, parentId = null, selfId) => items.some((l) => l.id !== selfId &&
    (kind !== 'folder' || (l.parentId ?? null) === parentId) && l.name.toLowerCase() === n.trim().toLowerCase())
  const create = () => {
    if (name.trim() && !exists(name)) { onCreate(name.trim()); setName('') }
  }
  const rows = kind === 'folder' ? flattenTree(items) : items.map((item) => ({ folder: item, depth: 0 }))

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
        {rows.map(({ folder: l, depth }) => (
          <Row key={l.id} kind={kind} item={l} depth={depth} t={t} onUpdate={onUpdate} exists={exists} onCreate={onCreate}
            onDelete={() => confirm(deleteConfirm) && onDelete(l.id)} />
        ))}
        <div className="dialog-foot"><button className="text-btn" onClick={onClose}>{t.done}</button></div>
      </div>
    </div>
  )
}

function Row({ kind, item, depth, t, onUpdate, onDelete, exists, onCreate }) {
  const [value, setValue] = useState(item.name)
  const [picking, setPicking] = useState(null) // 'style' | 'theme'
  const [sub, setSub] = useState(null) // name of a new subfolder being typed
  const commit = () => {
    const v = value.trim()
    if (v && v !== item.name && !exists(v, item.parentId ?? null, item.id)) onUpdate(item.id, { name: v })
    else setValue(item.name)
  }
  const addSub = () => {
    const v = (sub || '').trim()
    if (v && !exists(v, item.id)) { onCreate(v, { parentId: item.id }); setSub(null) }
  }
  const styleLabel = kind === 'folder' ? t.changeIcon : t.changeColor

  return (
    <div className="names-item" style={{ marginInlineStart: depth * 22 }}>
      <div className="label-row">
        <button className={`style-btn ${picking === 'style' ? 'open' : ''}`} onClick={() => setPicking((p) => (p === 'style' ? null : 'style'))}
          title={styleLabel} aria-label={styleLabel}
          style={kind === 'label' ? { color: labelColor(item) } : folderTheme(item) ? { color: folderTheme(item).accent } : undefined}>
          {kind === 'folder' ? <Icon name={folderIcon(item)} /> : <span className="color-dot" />}
        </button>
        <input value={value} onChange={(e) => setValue(e.target.value)} onBlur={commit} dir="auto"
          onKeyDown={(e) => e.key === 'Enter' && e.currentTarget.blur()} aria-label={t.rename} />
        {kind === 'folder' && (
          <button className={`icon-btn small ${sub !== null ? 'on' : ''}`} onClick={() => setSub((x) => (x === null ? '' : null))}
            title={t.addSubfolder} aria-label={t.addSubfolder}>
            <Icon name="folderPlus" size={18} />
          </button>
        )}
        {kind === 'folder' && (
          <button className={`icon-btn small ${picking === 'theme' ? 'on' : ''}`} onClick={() => setPicking((p) => (p === 'theme' ? null : 'theme'))}
            title={t.changeTheme} aria-label={t.changeTheme}>
            <Icon name="paint" size={18} />
          </button>
        )}
        <button className="icon-btn small" onClick={onDelete} title={t.delete} aria-label={t.delete}>
          <Icon name="trash" size={18} />
        </button>
      </div>
      {picking === 'style' && kind === 'folder' && (
        <div className="icon-grid" role="radiogroup" aria-label={styleLabel}>
          {FOLDER_ICONS.map((ic) => (
            <button key={ic} role="radio" aria-checked={folderIcon(item) === ic} className={folderIcon(item) === ic ? 'selected' : ''}
              onClick={() => { onUpdate(item.id, { icon: ic }); setPicking(null) }} aria-label={ic}>
              <Icon name={ic} size={20} />
            </button>
          ))}
        </div>
      )}
      {sub !== null && (
        <div className="label-row sub-row">
          <span className="style-btn static"><Icon name="folder" size={18} /></span>
          <input autoFocus value={sub} onChange={(e) => setSub(e.target.value)} placeholder={t.subfolderName} dir="auto"
            onKeyDown={(e) => { if (e.key === 'Enter') addSub(); if (e.key === 'Escape') { e.stopPropagation(); setSub(null) } }} />
          <button className="icon-btn small" onClick={addSub} disabled={!sub.trim() || exists(sub, item.id)} aria-label={t.done}><Icon name="check" size={18} /></button>
        </div>
      )}
      {picking === 'theme' && (
        <div className="theme-grid" role="radiogroup" aria-label={t.changeTheme}>
          {Object.entries(FOLDER_THEMES).map(([key, th]) => {
            const on = (item.theme || 'default') === key
            return (
              <button key={key} role="radio" aria-checked={on} className={on ? 'selected' : ''}
                onClick={() => { onUpdate(item.id, { theme: key }); setPicking(null) }}>
                <span className="theme-swatch" style={th ? { background: th.light, borderColor: th.accent } : undefined}>
                  <span style={th ? { background: th.accent } : undefined} />
                </span>
                {t.themes[key]}
              </button>
            )
          })}
        </div>
      )}
      {picking === 'style' && kind === 'label' && (
        <div className="label-colors" role="radiogroup" aria-label={styleLabel}>
          {Object.entries(LABEL_COLORS).map(([c, hex]) => (
            <button key={c} role="radio" aria-checked={(item.color || 'gray') === c} title={t.labelColors[c]} aria-label={t.labelColors[c]}
              className={(item.color || 'gray') === c ? 'selected' : ''} style={{ background: hex }}
              onClick={() => { onUpdate(item.id, { color: c }); setPicking(null) }}>
              {(item.color || 'gray') === c && <Icon name="check" size={14} />}
            </button>
          ))}
        </div>
      )}
    </div>
  )
}
