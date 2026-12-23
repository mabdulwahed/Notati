import { useMemo, useRef } from 'react'
import Icon from './Icon.jsx'
import { labelColor } from '../meta.js'
import { shortDate } from '../dates.js'
import { useLongPress } from '../longPress.js'
import { linkKey, splitLinks } from '../links.js'
import { shownLinks } from '../previews.js'

// The list only says what is attached; the note itself shows it.
const ATTACHMENT_ICONS = { image: 'image', video: 'play', file: 'attach' }

// A note's title and the text under it. A note with no title shows its first line in that place.
// `hidden` is the address that the picture already stands for.
function lines(note, hidden) {
  const text = splitLinks(note.text).filter((p) => !p.url || linkKey(p.url) !== hidden).map((p) => p.text).join('')
  const [first = '', ...rest] = text.split('\n').map((s) => s.trim()).filter(Boolean)
  return note.title.trim() ? { title: note.title, text: [first, ...rest].join(' ') } : { title: first, text: rest.join(' ') }
}

// One row of the list.
export default function NoteCard({ note, labelById, folderById, t, lang, showFolder, onOpen, current, selected, selecting, onSelect, previews }) {
  const row = useRef()
  const press = useLongPress(() => (selecting ? onSelect(note) : onOpen(note, row.current)), () => onSelect(note))
  const link = shownLinks(note).find((l) => previews.get(l.key)?.image)
  const { title, text } = useMemo(() => lines(note, link?.key), [note, link?.key])
  const folder = folderById[note.folderId]
  const labels = note.labels.map((id) => labelById[id]).filter(Boolean)
  const attached = Object.keys(ATTACHMENT_ICONS)
    .map((type) => ({ type, count: note.attachments.filter((a) => a.type === type).length })).filter((a) => a.count)

  return (
    <article ref={row} data-note={note.id} className={`note-card ${selected ? 'selected' : ''} ${current ? 'current' : ''}`} {...press} tabIndex={0}
      aria-current={current || undefined} onKeyDown={(e) => e.key === 'Enter' && e.target === e.currentTarget && press.onClick()}>
      {selected && <span className="select-mark" role="img" aria-label={t.isSelected}><Icon name="check" size={16} /></span>}
      <div className="row-text">
        <h3>
          {note.color !== 'default' && <span className={`color-dot dot-${note.color}`} role="img" aria-label={t.colors[note.color]} />}
          <bdi>{title || note.attachments[0]?.name || link?.url || '…'}</bdi>
          {note.pinned && <span className="row-pin" role="img" aria-label={t.pinned}><Icon name="pin" size={15} /></span>}
        </h3>
        {text && <p dir="auto">{text}</p>}
        <div className="row-meta">
          <span>{shortDate(note.updatedAt, t, lang)}</span>
          {attached.map(({ type, count }) => (
            <span key={type} role="img" aria-label={`${t.attTypes[type]}: ${count}`} title={t.attTypes[type]}><Icon name={ATTACHMENT_ICONS[type]} size={14} /> {count}</span>
          ))}
          {showFolder && folder && <span><Icon name="book" size={14} /> <bdi>{folder.name}</bdi></span>}
          {labels.map((l) => <bdi key={l.id} className="row-label" style={{ '--lc': labelColor(l) }}>#{l.name}</bdi>)}
        </div>
      </div>
      {link && <img className="row-image" src={previews.get(link.key).image} alt="" draggable="false" />}
    </article>
  )
}
