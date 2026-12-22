import Icon from './Icon.jsx'
import { folderIcon } from '../meta.js'
import { flattenTree } from '../folders.js'

export default function FolderPicker({ folders, value, onChange, t, title = t.moveTo }) {
  const options = [{ id: null, name: t.inbox, icon: 'inbox', depth: 0 },
    ...flattenTree(folders).map(({ folder: f, depth }) => ({ ...f, icon: folderIcon(f), depth }))]
  return (
    <div className="folder-picker" role="listbox" aria-label={title} onClick={(e) => e.stopPropagation()}>
      <div className="label-picker-title">{title}</div>
      {options.map((f) => (
        <button key={f.id ?? 'inbox'} role="option" aria-selected={value === f.id}
          className={`picker-row ${value === f.id ? 'selected' : ''}`} style={{ paddingInlineStart: 6 + f.depth * 18 }} onClick={() => onChange(f.id)}>
          <Icon name={f.icon} size={18} /> <span dir="auto">{f.name}</span>
          {value === f.id && <Icon name="check" size={16} />}
        </button>
      ))}
    </div>
  )
}
