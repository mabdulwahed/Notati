import { useState } from 'react'
import Icon from './Icon.jsx'
import ColorPicker from './ColorPicker.jsx'
import FolderPicker from './FolderPicker.jsx'
import { useBack } from '../back.js'

// Covers the top bar while notes are selected. `run(kind, value)` applies an action to all of them.
export default function SelectionBar({ notes, folders, inTrash, t, run, onClose }) {
  const [popover, setPopover] = useState(null) // 'color' | 'folder'
  useBack(!!popover, () => setPopover(null))
  const allPinned = notes.every((n) => n.pinned)
  const allArchived = notes.every((n) => n.archived)
  const shared = (key) => (notes.every((n) => n[key] === notes[0][key]) ? notes[0][key] : undefined)
  const toggle = (name) => () => setPopover((p) => (p === name ? null : name))
  const Action = ({ icon, label, onClick, open }) => (
    <button className="icon-btn" onClick={onClick} title={label} aria-label={label} aria-expanded={open}><Icon name={icon} /></button>
  )

  return (
    <div className="select-bar" role="toolbar" aria-label={t.selected(notes.length)}>
      <Action icon="close" label={t.cancelSelection} onClick={onClose} />
      <span className="select-count" role="status" aria-label={t.selected(notes.length)}>{notes.length}</span>
      <div className="select-actions">
        {inTrash ? (
          <>
            <Action icon="restore" label={t.restore} onClick={() => run('restore')} />
            <Action icon="deleteForever" label={t.deleteForever} onClick={() => run('deleteForever')} />
          </>
        ) : (
          <>
            <Action icon={allPinned ? 'pinOff' : 'pin'} label={allPinned ? t.unpin : t.pin} onClick={() => run('pin', !allPinned)} />
            <Action icon="palette" label={t.color} onClick={toggle('color')} open={popover === 'color'} />
            <Action icon="folderMove" label={t.moveTo} onClick={toggle('folder')} open={popover === 'folder'} />
            <Action icon={allArchived ? 'unarchive' : 'archive'} label={allArchived ? t.unarchive : t.archiveAction} onClick={() => run('archive', !allArchived)} />
            <Action icon="trash" label={t.delete} onClick={() => run('trash')} />
          </>
        )}
      </div>
      {popover && (
        <div className="popover">
          {popover === 'color'
            ? <ColorPicker value={shared('color')} t={t} onChange={(c) => run('color', c)} />
            : <FolderPicker folders={folders} value={shared('folderId')} t={t} onChange={(id) => run('move', id)} />}
        </div>
      )}
    </div>
  )
}
