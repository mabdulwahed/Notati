import { useMemo, useRef, useState } from 'react'
import Icon from './Icon.jsx'
import ColorPicker from './ColorPicker.jsx'
import FolderPicker from './FolderPicker.jsx'
import { cleanHtml } from '../sanitize.js'
import LabelChip from './LabelChip.jsx'
import { folderIcon } from '../meta.js'
import { useBack } from '../back.js'
import { useLongPress } from '../longPress.js'
import { shownLinks } from '../previews.js'
import { LinkStrip } from './LinkCards.jsx'
import { shortDate } from '../dates.js'

// The list only says what is attached; the note itself shows it.
const ATTACHMENT_ICONS = { image: 'image', video: 'play', file: 'attach' }

// `row` is the list view: a line of a group, with its date and the start of its text. Otherwise it is a card of the grid.
export default function NoteCard({ note, row, dateField, lang, labelById, folderById, folders, t, actions, inTrash, showFolder, onOpen, selected, selecting, onSelect, previews }) {
  const [popover, setPopover] = useState(null) // 'color' | 'folder'
  useBack(!!popover, () => setPopover(null))
  const card = useRef()
  const press = useLongPress(() => (selecting ? onSelect(note) : onOpen(note, card.current)), () => onSelect(note))
  const stop = (fn) => (e) => { e.stopPropagation(); fn() }
  const html = useMemo(() => (row ? '' : cleanHtml(note.body)), [row, note.body])
  const links = shownLinks(note)
  const folder = folderById[note.folderId]
  const attached = Object.keys(ATTACHMENT_ICONS)
    .map((type) => ({ type, count: note.attachments.filter((a) => a.type === type).length })).filter((a) => a.count)
  const pin = !inTrash && (!selecting || note.pinned) && (
    <button className={`icon-btn small pin-btn ${note.pinned ? 'on' : ''}`} onClick={stop(() => actions.togglePin(note))}
      title={note.pinned ? t.unpin : t.pin} aria-label={note.pinned ? t.unpin : t.pin}>
      <Icon name="pin" size={18} />
    </button>
  )
  const attachedCounts = attached.length > 0 && (
    <div className="att-count">
      {attached.map(({ type, count }) => (
        <span key={type} role="img" aria-label={`${t.attTypes[type]}: ${count}`} title={t.attTypes[type]}>
          <Icon name={ATTACHMENT_ICONS[type]} size={16} /> {count}
        </span>
      ))}
    </div>
  )
  const text = row ? note.text.replace(/\s+/g, ' ').trim() : ''
  const toggle = (name) => stop(() => setPopover((p) => (p === name ? null : name)))

  return (
    <article ref={card} data-note={note.id} className={`note-card note-${note.color} ${selected ? 'selected' : ''}`} {...press} tabIndex={0}
      onKeyDown={(e) => e.key === 'Enter' && e.target === e.currentTarget && press.onClick()} onMouseLeave={() => setPopover(null)}>
      {selected && !row && <span className="select-mark" role="img" aria-label={t.isSelected}><Icon name="check" size={16} /></span>}
      <div className="card-body">
        {row ? (
          <div className="row-main">
            <span className="row-mark" {...(selected && { role: 'img', 'aria-label': t.isSelected })}>{selected && <Icon name="check" size={16} />}</span>
            <div className="row-text">
              <h3 dir="auto">{note.title || text.slice(0, 120) || (attached.length ? t.attTypes[attached[0].type] : t.untitled)}</h3>
              <p><time dateTime={note[dateField]}>{shortDate(note[dateField], lang)}</time>{note.title && text && <bdi>{text.slice(0, 600)}</bdi>}</p>
            </div>
            {attachedCounts}
          </div>
        ) : (
          <>
            {note.title ? <div className="card-head"><h3 dir="auto">{note.title}</h3>{pin}</div> : pin}
            {note.text.trim() && <div className="rich-preview" dangerouslySetInnerHTML={{ __html: html }} />}
            {!note.title && !note.text.trim() && !attached.length && <p className="muted">…</p>}
            {attachedCounts}
          </>
        )}
        {(note.labels.some((id) => labelById[id]) || (showFolder && folder)) && (
          <div className="chips">
            {showFolder && folder && (
              <span className="chip folder-chip" dir="auto"><Icon name={folderIcon(folder)} size={13} /> {folder.name}</span>
            )}
            {note.labels.filter((id) => labelById[id]).map((id) => <LabelChip key={id} label={labelById[id]} />)}
          </div>
        )}
        {!selecting && <div className="card-actions">
          {row && pin}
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
      {links.length > 0 && <LinkStrip links={links} previews={previews} selecting={selecting} />}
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
