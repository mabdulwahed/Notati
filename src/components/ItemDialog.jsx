import { useId, useRef, useState } from 'react'
import Icon from './Icon.jsx'
import { useBack } from '../back.js'
import Sheet from './Sheet.jsx'
import { COVERS, Cover, folderCover, pictureCover } from '../covers.jsx'
import { LABEL_COLORS, FOLDER_THEMES, labelColor } from '../meta.js'
import { alertDialog, confirmDialog } from '../dialogs.js'

// Everything that can be done to a folder or label. With no `item` it creates one, inside `parentId` for subfolders.
export default function ItemDialog({ kind, item, parentId = null, items, t, onClose, onCreate, onUpdate, onDelete }) {
  const [step, setStep] = useState(item ? 'menu' : 'create') // 'menu' | 'create' | 'subfolder' | 'rename' | 'cover' | 'theme' | 'color'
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
    <button className={`menu-row ${danger ? 'danger' : ''}`} onClick={onClick}><Icon name={icon} /> {label}</button>
  )

  return (
    <Sheet title={title} onClose={onClose} mark={item && (
      <span className="item-mark" style={isFolder ? undefined : { color: labelColor(item) }}>
        {isFolder ? <Cover name={folderCover(item)} width={24} /> : <Icon name="label" />}
      </span>
    )}>

      {step === 'menu' && (
        <>
          <Row icon="edit" label={t.rename} onClick={() => setStep('rename')} />
          {isFolder && <Row icon="image" label={t.changeCover} onClick={() => setStep('cover')} />}
          {isFolder && <Row icon="paint" label={t.changeTheme} onClick={() => setStep('theme')} />}
          {isFolder && <Row icon="folderPlus" label={t.addSubfolder} onClick={() => setStep('subfolder')} />}
          {!isFolder && <Row icon="palette" label={t.changeColor} onClick={() => setStep('color')} />}
          <Row icon="trash" label={t.delete} danger onClick={async () => {
            if (await confirmDialog(isFolder ? t.deleteFolderConfirm : t.deleteLabelConfirm, { danger: true, okLabel: t.delete })) { onDelete(item.id); onClose() }
          }} />
        </>
      )}

      {step === 'create' && (isFolder
        ? <NewFolderForm t={t} taken={(n) => taken(n, parentId)} onSubmit={(name, extra) => { onCreate(name, { parentId, ...extra }); onClose() }} />
        : <NewLabelForm t={t} taken={(n) => taken(n)} onSubmit={(name, extra) => { onCreate(name, extra); onClose() }} />)}
      {step === 'subfolder' && (
        <NewFolderForm t={t} label={t.subfolderName} taken={(n) => taken(n, item.id)} onSubmit={(name, extra) => { onCreate(name, { parentId: item.id, ...extra }); onClose() }} />
      )}
      {step === 'rename' && (
        <NameForm t={t} initial={item.name} label={isFolder ? t.folderName : t.labelName} action={t.save}
          taken={(n) => taken(n, item.parentId ?? null, item.id)} onSubmit={(name) => (name === item.name ? onClose() : update({ name }))} />
      )}

      {step === 'cover' && (
        <div className="cover-grid" role="radiogroup" aria-label={title}>
          <PictureCover t={t} onPick={(coverImage) => update({ cover: 'image', coverImage })}>{t.coverPicture}</PictureCover>
          {COVERS.map((c) => {
            const on = folderCover(item) === c
            return (
              <button key={c} role="radio" aria-checked={on} aria-label={t.coverNames[c]} title={t.coverNames[c]} className={on ? 'selected' : ''}
                onClick={() => update({ cover: c, coverImage: undefined })}><Cover name={c} width={60} /></button>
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
      {step === 'color' && <LabelColors t={t} value={item.color || 'gray'} onChange={(color) => update({ color })} />}
    </Sheet>
  )
}

// The name of something new, or a new name. `children` is what else can be chosen with it.
export function NameForm({ t, initial = '', label, action, taken, onSubmit, children }) {
  const [name, setName] = useState(initial)
  const id = useId()
  const value = name.trim()
  const exists = !!value && taken(value)
  return (
    <form className="create-form" onSubmit={(e) => { e.preventDefault(); if (value && !exists) onSubmit(value) }}>
      <div className="name-field">
        <label htmlFor={id}>{label}</label>
        <input id={id} className="name-input" autoFocus autoComplete="off" value={name} onChange={(e) => setName(e.target.value)} placeholder=" " aria-invalid={exists} dir="auto" />
      </div>
      {exists && <p className="name-error" role="alert">{t.nameTaken}</p>}
      {children}
      <button type="submit" className="filled-btn" disabled={!value || exists}>{action}</button>
    </form>
  )
}

const keepKeyboard = (e) => e.preventDefault()

// A new folder with its cover. One is already chosen, and it stays first in the row.
export function NewFolderForm({ t, label = t.folderName, taken, onSubmit }) {
  const [first] = useState(() => COVERS[Math.floor(Math.random() * COVERS.length)])
  const [look, setLook] = useState({ cover: first })
  return (
    <NameForm t={t} label={label} action={t.create} taken={taken} onSubmit={(name) => onSubmit(name, look)}>
      <p className="pick-title">{t.cover}</p>
      <div className="cover-row" role="radiogroup" aria-label={t.cover}>
        <PictureCover t={t} picked={look.coverImage} onPick={(coverImage) => setLook({ cover: 'image', coverImage })} />
        {[first, ...COVERS.filter((c) => c !== first)].map((c) => (
          <button key={c} type="button" role="radio" aria-checked={look.cover === c} aria-label={t.coverNames[c]} title={t.coverNames[c]}
            className={look.cover === c ? 'selected' : ''} onMouseDown={keepKeyboard} onClick={() => setLook({ cover: c })}><Cover name={c} width={60} /></button>
        ))}
      </div>
    </NameForm>
  )
}

function NewLabelForm({ t, taken, onSubmit }) {
  const [color, setColor] = useState('gray')
  return (
    <NameForm t={t} label={t.labelName} action={t.create} taken={taken} onSubmit={(name) => onSubmit(name, { color })}>
      <p className="pick-title">{t.color}</p>
      <LabelColors t={t} value={color} onChange={setColor} />
    </NameForm>
  )
}

function LabelColors({ t, value, onChange }) {
  return (
    <div className="label-colors" role="radiogroup" aria-label={t.color}>
      {Object.entries(LABEL_COLORS).map(([c, hex]) => (
        <button key={c} type="button" role="radio" aria-checked={value === c} title={t.labelColors[c]} aria-label={t.labelColors[c]}
          className={value === c ? 'selected' : ''} style={{ background: hex }} onMouseDown={keepKeyboard} onClick={() => onChange(c)}>
          {value === c && <Icon name="check" size={18} />}
        </button>
      ))}
    </div>
  )
}

// A photo from the device as a cover. `picked` is the one chosen before the folder is made.
function PictureCover({ t, picked, onPick, children }) {
  const input = useRef()
  const pick = async (field) => {
    const [file] = field.files
    field.value = ''
    if (!file) return
    const image = await pictureCover(file).catch((e) => console.warn('reading the cover failed', e))
    if (image) onPick(image)
    else alertDialog(t.coverFailed)
  }
  return (
    <>
      <button type="button" className={`cover-pick ${picked ? 'selected' : ''}`} aria-label={t.coverPicture} title={t.coverPicture} onClick={() => input.current.click()}>
        {picked ? <Cover name={picked} width={60} /> : <span className="cover new" style={{ '--w': '60px' }}><Icon name="image" /></span>}
        {children}
      </button>
      <input ref={input} type="file" accept="image/*" hidden onChange={(e) => pick(e.target)} />
    </>
  )
}
