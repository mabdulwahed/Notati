import { useState } from 'react'
import Icon from './Icon.jsx'
import ColorPicker from './ColorPicker.jsx'

export default function NoteCard({ note, labelName, t, actions, inTrash, onOpen }) {
  const [palette, setPalette] = useState(false)
  const stop = (fn) => (e) => { e.stopPropagation(); fn() }
  const pin = !inTrash && (
    <button className={`icon-btn small pin-btn ${note.pinned ? 'on' : ''}`} onClick={stop(() => actions.togglePin(note))}
      title={note.pinned ? t.unpin : t.pin} aria-label={note.pinned ? t.unpin : t.pin}>
      <Icon name="pin" size={18} />
    </button>
  )

  return (
    <article className={`note-card note-${note.color}`} onClick={() => onOpen(note)} tabIndex={0}
      onKeyDown={(e) => e.key === 'Enter' && onOpen(note)} onMouseLeave={() => setPalette(false)}>
      {note.title ? <div className="card-head"><h3 dir="auto">{note.title}</h3>{pin}</div> : pin}
      {note.body && <p dir="auto">{note.body}</p>}
      {!note.title && !note.body && <p className="muted">…</p>}
      {note.labels.length > 0 && (
        <div className="chips">
          {note.labels.filter((id) => labelName[id]).map((id) => <span key={id} className="chip" dir="auto">{labelName[id]}</span>)}
        </div>
      )}
      <div className="card-actions">
        {inTrash ? (
          <>
            <button className="icon-btn small" onClick={stop(() => actions.deleteForever(note))} title={t.deleteForever} aria-label={t.deleteForever}><Icon name="deleteForever" size={18} /></button>
            <button className="icon-btn small" onClick={stop(() => actions.restore(note))} title={t.restore} aria-label={t.restore}><Icon name="restore" size={18} /></button>
          </>
        ) : (
          <>
            <button className="icon-btn small" onClick={stop(() => setPalette((p) => !p))} title={t.color} aria-label={t.color}><Icon name="palette" size={18} /></button>
            <button className="icon-btn small" onClick={stop(() => actions.archive(note))} title={note.archived ? t.unarchive : t.archiveAction} aria-label={note.archived ? t.unarchive : t.archiveAction}><Icon name={note.archived ? 'unarchive' : 'archive'} size={18} /></button>
            <button className="icon-btn small" onClick={stop(() => actions.trash(note))} title={t.delete} aria-label={t.delete}><Icon name="trash" size={18} /></button>
          </>
        )}
      </div>
      {palette && (
        <div className="popover card-popover">
          <ColorPicker value={note.color} t={t} onChange={(c) => { actions.setColor(note, c); setPalette(false) }} />
        </div>
      )}
    </article>
  )
}
