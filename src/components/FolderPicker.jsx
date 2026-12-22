import Icon from './Icon.jsx'
import { folderIcon } from '../meta.js'

export default function FolderPicker({ folders, value, onChange, t }) {
  const options = [{ id: null, name: t.inbox, icon: 'inbox' }, ...folders.map((f) => ({ ...f, icon: folderIcon(f) }))]
  return (
    <div className="folder-picker" role="listbox" aria-label={t.moveTo} onClick={(e) => e.stopPropagation()}>
      <div className="label-picker-title">{t.moveTo}</div>
      {options.map((f) => (
        <button key={f.id ?? 'inbox'} role="option" aria-selected={value === f.id}
          className={`picker-row ${value === f.id ? 'selected' : ''}`} onClick={() => onChange(f.id)}>
          <Icon name={f.icon} size={18} /> <span dir="auto">{f.name}</span>
          {value === f.id && <Icon name="check" size={16} />}
        </button>
      ))}
    </div>
  )
}
