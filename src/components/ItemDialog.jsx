import { useRef, useState } from 'react'
import Icon from './Icon.jsx'
import { useBack } from '../back.js'
import { COVERS, Cover, folderCover } from '../covers.jsx'
import { LABEL_COLORS, FOLDER_THEMES, labelColor } from '../meta.js'

// Everything that can be done to a folder or label. With no `item` it creates one, inside `parentId` for subfolders.
export default function ItemDialog({ kind, item, parentId = null, items, t, onClose, onCreate, onUpdate, onDelete }) {
  const [step, setStep] = useState(item ? 'menu' : 'create') // 'menu' | 'create' | 'subfolder' | 'rename' | 'cover' | 'theme' | 'color'
  const openedAt = useRef(Date.now())
  const isFolder = kind === 'folder'
  useBack(!!item && step !== 'menu', () => setStep('menu'))

  // Names must be unique among siblings (folders) or overall (labels).
  const taken = (name, parent, selfId) => items.some((x) => x.id !== selfId &&
    (!isFolder || (x.parentId ?? null) === parent) && x.name.toLowerCase() === name.toLowerCase())
  const update = (patch) => { onUpdate(item.id, patch); onClose() }

  const newTitle = isFolder ? t.newFolder : t.createLabel
  const title = { menu: item?.name, create: parentId ? t.addSubfolder : newTitle, subfolder: t.addSubfolder,
    rename: t.rename, cover: t.changeCover, theme: t.changeTheme, color: t.changeColor }[step]
  const Row = ({ icon, label, onClick, danger }) => (
    <button className={`menu-row ${danger ? 'danger' : ''}`} onClick={onClick}><Icon name={icon} size={20} /> {label}</button>
  )

  return (
    // The finger that opened the menu with a long press may still be lifting, so ignore the backdrop for a moment.
    <div className="modal-backdrop center" onMouseDown={(e) => e.target === e.currentTarget && Date.now() - openedAt.current > 500 && onClose()}>
      <div className="dialog item-dialog" role="dialog" aria-modal="true" aria-label={title}>
        <h2>
          {item && (
            <span className="item-mark" style={isFolder ? undefined : { color: labelColor(item) }}>
              {isFolder ? <Cover name={folderCover(item)} width={24} /> : <Icon name="label" size={20} />}
            </span>
          )}
          <bdi>{title}</bdi>
        </h2>

        {step === 'menu' && (
          <>
            <Row icon="edit" label={t.rename} onClick={() => setStep('rename')} />
            {isFolder && <Row icon="image" label={t.changeCover} onClick={() => setStep('cover')} />}
            {isFolder && <Row icon="paint" label={t.changeTheme} onClick={() => setStep('theme')} />}
            {isFolder && <Row icon="folderPlus" label={t.addSubfolder} onClick={() => setStep('subfolder')} />}
            {!isFolder && <Row icon="palette" label={t.changeColor} onClick={() => setStep('color')} />}
            <Row icon="trash" label={t.delete} danger onClick={() => {
              if (confirm(isFolder ? t.deleteFolderConfirm : t.deleteLabelConfirm)) { onDelete(item.id); onClose() }
            }} />
          </>
        )}

        {step === 'create' && (
          <NameForm t={t} placeholder={isFolder ? t.createFolder : t.labelName} action={t.create} onCancel={onClose}
            taken={(n) => taken(n, parentId)} onSubmit={(name) => { onCreate(name, isFolder ? { parentId } : {}); onClose() }} />
        )}
        {step === 'subfolder' && (
          <NameForm t={t} placeholder={t.subfolderName} action={t.create} onCancel={() => setStep('menu')}
            taken={(n) => taken(n, item.id)} onSubmit={(name) => { onCreate(name, { parentId: item.id }); onClose() }} />
        )}
        {step === 'rename' && (
          <NameForm t={t} initial={item.name} placeholder={t.rename} action={t.save} onCancel={() => setStep('menu')}
            taken={(n) => taken(n, item.parentId ?? null, item.id)} onSubmit={(name) => (name === item.name ? onClose() : update({ name }))} />
        )}

        {step === 'cover' && (
          <div className="cover-grid" role="radiogroup" aria-label={title}>
            {COVERS.map((c) => {
              const on = folderCover(item) === c
              return (
                <button key={c} role="radio" aria-checked={on} aria-label={t.coverNames[c]} title={t.coverNames[c]} className={on ? 'selected' : ''}
                  onClick={() => update({ cover: c })}><Cover name={c} width={60} /></button>
              )
            })}
          </div>
        )}
        {step === 'theme' && (
          <div className="theme-grid" role="radiogroup" aria-label={title}>
            {Object.entries(FOLDER_THEMES).map(([key, th]) => {
              const on = (item.theme || 'default') === key
              return (
                <button key={key} role="radio" aria-checked={on} className={on ? 'selected' : ''} onClick={() => update({ theme: key })}>
                  <span className="theme-swatch" style={th ? { background: th.light, borderColor: th.accent } : undefined}>
                    <span style={th ? { background: th.accent } : undefined} />
                  </span>
                  {t.themes[key]}
                </button>
              )
            })}
          </div>
        )}
        {step === 'color' && (
          <div className="label-colors" role="radiogroup" aria-label={title}>
            {Object.entries(LABEL_COLORS).map(([c, hex]) => {
              const on = (item.color || 'gray') === c
              return (
                <button key={c} role="radio" aria-checked={on} title={t.labelColors[c]} aria-label={t.labelColors[c]}
                  className={on ? 'selected' : ''} style={{ background: hex }} onClick={() => update({ color: c })}>
                  {on && <Icon name="check" size={14} />}
                </button>
              )
            })}
          </div>
        )}
      </div>
    </div>
  )
}

function NameForm({ t, initial = '', placeholder, action, taken, onSubmit, onCancel }) {
  const [name, setName] = useState(initial)
  const value = name.trim()
  const exists = !!value && taken(value)
  return (
    <form onSubmit={(e) => { e.preventDefault(); if (value && !exists) onSubmit(value) }}>
      <input className="name-input" autoFocus value={name} onChange={(e) => setName(e.target.value)} placeholder={placeholder}
        aria-label={placeholder} aria-invalid={exists} dir="auto" />
      {exists && <p className="name-error">{t.nameTaken}</p>}
      <div className="dialog-foot">
        <button type="button" className="text-btn" onClick={onCancel}>{t.cancel}</button>
        <button type="submit" className="text-btn" disabled={!value || exists}>{action}</button>
      </div>
    </form>
  )
}
