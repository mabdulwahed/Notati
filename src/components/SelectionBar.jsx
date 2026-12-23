import { useState } from 'react'
import Icon from './Icon.jsx'
import ColorPicker from './ColorPicker.jsx'
import FolderPicker from './FolderPicker.jsx'

// Covers the top bar while notes are selected. `run(kind, value)` applies an action to all of them.
export default function SelectionBar({ notes, folders, inTrash, t, run, onClose }) {
  const [popover, setPopover] = useState(null) // 'color' | 'folder'
  const allPinned = notes.every((n) => n.pinned)
  const allArchived = notes.every((n) => n.archived)
  const shared = (key) => (notes.every((n) => n[key] === notes[0][key]) ? notes[0][key] : undefined)
  const closePopover = () => setPopover(null)
  const Action = ({ icon, label, onClick, menu }) => (
    <button className="icon-btn" onClick={onClick} title={label} aria-label={label} aria-haspopup={menu && 'dialog'}><Icon name={icon} /></button>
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
            <Action icon="palette" label={t.color} onClick={() => setPopover('color')} menu />
            <Action icon="folderMove" label={t.moveTo} onClick={() => setPopover('folder')} menu />
            <Action icon={allArchived ? 'unarchive' : 'archive'} label={allArchived ? t.unarchive : t.archiveAction} onClick={() => run('archive', !allArchived)} />
            <Action icon="trash" label={t.delete} onClick={() => run('trash')} />
          </>
        )}
      </div>
      {popover === 'color' && <ColorPicker value={shared('color')} t={t} onChange={(c) => run('color', c)} onClose={closePopover} />}
      {popover === 'folder' && <FolderPicker folders={folders} value={shared('folderId')} t={t} onChange={(id) => run('move', id)} onClose={closePopover} />}
    </div>
  )
}
