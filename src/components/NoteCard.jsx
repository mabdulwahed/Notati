import { useMemo, useState } from 'react'
import Icon from './Icon.jsx'
import ColorPicker from './ColorPicker.jsx'
import FolderPicker from './FolderPicker.jsx'
import { Thumb } from './Attachments.jsx'
import { cleanHtml } from '../sanitize.js'
import LabelChip from './LabelChip.jsx'
import { folderIcon } from '../meta.js'
import { useBack } from '../back.js'
import { useLongPress } from '../longPress.js'

export default function NoteCard({ note, labelById, folderById, folders, t, actions, inTrash, showFolder, onOpen, selected, selecting, onSelect }) {
  const [popover, setPopover] = useState(null) // 'color' | 'folder'
  useBack(!!popover, () => setPopover(null))
  const press = useLongPress(() => (selecting ? onSelect(note) : onOpen(note)), () => onSelect(note))
  const stop = (fn) => (e) => { e.stopPropagation(); fn() }
  const html = useMemo(() => cleanHtml(note.body), [note.body])
  const folder = folderById[note.folderId]
  const cover = note.attachments.find((a) => a.type !== 'file' && a.hasThumb)
  const extra = note.attachments.length - (cover ? 1 : 0)
  const pin = !inTrash && (!selecting || note.pinned) && (
    <button className={`icon-btn small pin-btn ${note.pinned ? 'on' : ''}`} onClick={stop(() => actions.togglePin(note))}
      title={note.pinned ? t.unpin : t.pin} aria-label={note.pinned ? t.unpin : t.pin}>
      <Icon name="pin" size={18} />
    </button>
  )
  const toggle = (name) => stop(() => setPopover((p) => (p === name ? null : name)))

  return (
    <article className={`note-card note-${note.color} ${cover ? 'has-cover' : ''} ${selected ? 'selected' : ''}`} {...press} tabIndex={0}
      onKeyDown={(e) => e.key === 'Enter' && e.target === e.currentTarget && press.onClick()} onMouseLeave={() => setPopover(null)}>
      {selected && <span className="select-mark" role="img" aria-label={t.isSelected}><Icon name="check" size={16} /></span>}
      {cover && (
        <div className="cover">
          <Thumb att={cover} />
          {extra > 0 && <span className="more-badge"><Icon name="attach" size={14} /> +{extra}</span>}
        </div>
      )}
      <div className="card-body">
        {note.title ? <div className="card-head"><h3 dir="auto">{note.title}</h3>{pin}</div> : pin}
        {note.text.trim() && <div className="rich-preview" dangerouslySetInnerHTML={{ __html: html }} />}
        {!note.title && !note.text.trim() && !cover && !extra && <p className="muted">…</p>}
        {!cover && extra > 0 && <div className="att-count"><Icon name="attach" size={16} /> {extra}</div>}
        {(note.labels.some((id) => labelById[id]) || (showFolder && folder)) && (
          <div className="chips">
            {showFolder && folder && (
              <span className="chip folder-chip" dir="auto"><Icon name={folderIcon(folder)} size={13} /> {folder.name}</span>
            )}
            {note.labels.filter((id) => labelById[id]).map((id) => <LabelChip key={id} label={labelById[id]} />)}
          </div>
        )}
        {!selecting && <div className="card-actions">
          {inTrash ? (
            <>
              <button className="icon-btn small" onClick={stop(() => actions.deleteForever(note))} title={t.deleteForever} aria-label={t.deleteForever}><Icon name="deleteForever" size={18} /></button>
              <button className="icon-btn small" onClick={stop(() => actions.restore(note))} title={t.restore} aria-label={t.restore}><Icon name="restore" size={18} /></button>
            </>
          ) : (
            <>
              <button className="icon-btn small" onClick={toggle('color')} title={t.color} aria-label={t.color}><Icon name="palette" size={18} /></button>
              <button className="icon-btn small" onClick={toggle('folder')} title={t.moveTo} aria-label={t.moveTo}><Icon name="folderMove" size={18} /></button>
              <button className="icon-btn small" onClick={stop(() => actions.archive(note))} title={note.archived ? t.unarchive : t.archiveAction} aria-label={note.archived ? t.unarchive : t.archiveAction}><Icon name={note.archived ? 'unarchive' : 'archive'} size={18} /></button>
              <button className="icon-btn small" onClick={stop(() => actions.trash(note))} title={t.delete} aria-label={t.delete}><Icon name="trash" size={18} /></button>
            </>
          )}
        </div>}
      </div>
      {popover === 'color' && (
        <div className="popover card-popover">
          <ColorPicker value={note.color} t={t} onChange={(c) => { actions.setColor(note, c); setPopover(null) }} />
        </div>
      )}
      {popover === 'folder' && (
        <div className="popover card-popover">
          <FolderPicker folders={folders} value={folder ? note.folderId : null} t={t}
            onChange={(id) => { actions.move(note, id); setPopover(null) }} />
        </div>
      )}
    </article>
  )
}
