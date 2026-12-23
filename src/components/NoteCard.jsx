import { useMemo, useRef } from 'react'
import Icon from './Icon.jsx'
import { labelColor } from '../meta.js'
import { shortDate } from '../dates.js'
import { useLongPress } from '../longPress.js'
import { together, useSwipe } from '../swipe.js'
import { findRanges } from '../search.js'
import Marked from './Marked.jsx'
import { linkKey, splitLinks } from '../links.js'
import { shownLinks } from '../previews.js'

// The list only says what is attached; the note itself shows it.
const ATTACHMENT_ICONS = { image: 'image', video: 'play', file: 'attach' }

// A note's title and the text under it. A note with no title shows its first line in that place.
// `hidden` is the address that the picture already stands for.
function lines(note, hidden, source = note.text) {
  const text = splitLinks(source).filter((p) => !p.url || linkKey(p.url) !== hidden).map((p) => p.text).join('')
  const [first = '', ...rest] = text.split('\n').map((s) => s.trim()).filter(Boolean)
  return note.title.trim() ? { title: note.title, text: [first, ...rest].join(' ') } : { title: first, text: rest.join(' ') }
}

// How many tasks a row shows, by the size of the preview.
const TASKS_SHOWN = { title: 0, short: 1, medium: 3, full: 8 }

// The tasks of a note apart from the rest of its text, or null when it has none.
const taskCache = new WeakMap()
function splitTasks(note) {
  if (!note.body.includes('data-type="taskItem"')) return null
  let cached = taskCache.get(note)
  if (cached) return cached
  const { body } = new DOMParser().parseFromString(note.body, 'text/html')
  const tasks = [...body.querySelectorAll('li[data-type="taskItem"]')].map((li) => {
    const own = li.cloneNode(true)
    own.querySelectorAll('ul, ol').forEach((list) => list.remove())
    return { done: li.dataset.checked === 'true', text: own.textContent.trim() }
  }).filter((task) => task.text)
  body.querySelectorAll('ul[data-type="taskList"]').forEach((list) => list.remove())
  cached = { tasks, text: [...body.querySelectorAll('p, h1, h2, summary, pre')].map((el) => el.textContent).join('\n') }
  taskCache.set(note, cached)
  return cached
}

// What a row says: a title, the text under it, and its tasks. The tasks that were searched for come first.
function contents(note, hidden, words) {
  const split = splitTasks(note)
  const { title, text } = lines(note, hidden, split?.text)
  let tasks = split?.tasks || []
  if (!title && tasks.length) return { title: tasks[0].text, text, tasks: tasks.slice(1) }
  if (words?.length) {
    const has = (task) => findRanges(task.text, words).length > 0
    tasks = [...tasks.filter(has), ...tasks.filter((task) => !has(task))]
  }
  return { title, text: fromWord(text, words), tasks }
}

// A long text starts a little before the first word that was searched for, or the row might not show it.
const BEFORE = 24
function fromWord(text, words) {
  const at = words?.length ? findRanges(text, words)[0]?.[0] : 0
  if (!at || at < 60) return text
  const space = text.lastIndexOf(' ', at - BEFORE)
  return `… ${text.slice(space === -1 ? at - BEFORE : space + 1)}`
}

// One row of the list. `onSwipe` archives it, or takes it out of the archive, and `leaves` says whether it then goes from this list.
// `words` are the ones searched for.
export default function NoteCard({ note, labelById, folderById, t, lang, showFolder, onOpen, current, selected, selecting, onSelect, previews, words, preview, onSwipe, leaves }) {
  const row = useRef()
  const press = useLongPress(() => (selecting ? onSelect(note) : onOpen(note)), () => onSelect(note))
  const swipe = useSwipe(row, selecting ? undefined : onSwipe && (() => onSwipe(note)), leaves)
  const link = shownLinks(note).find((l) => previews.get(l.key)?.image)
  const { title, text, tasks } = useMemo(() => contents(note, link?.key, words), [note, link?.key, words])
  const shownTasks = tasks.slice(0, TASKS_SHOWN[preview])
  const folder = folderById[note.folderId]
  const labels = note.labels.map((id) => labelById[id]).filter(Boolean)
  const attached = Object.keys(ATTACHMENT_ICONS)
    .map((type) => ({ type, count: note.attachments.filter((a) => a.type === type).length })).filter((a) => a.count)

  return (
    <div className="note-row">
      {onSwipe && <span className="swipe-hint" aria-hidden="true"><Icon name={note.archived ? 'unarchive' : 'archive'} /></span>}
      <article ref={row} data-note={note.id} data-color={note.color} className={`note-card ${selected ? 'selected' : ''} ${current ? 'current' : ''}`} {...together(press, swipe)} tabIndex={0}
        aria-current={current || undefined} onKeyDown={(e) => e.key === 'Enter' && e.target === e.currentTarget && press.onClick()}>
        {selected && <span className="select-mark" role="img" aria-label={t.isSelected}><Icon name="check" size={18} /></span>}
        <div className="row-text">
          <h3>
            <bdi>{(title && <Marked text={title} words={words} />) || note.attachments[0]?.name || link?.url || '…'}</bdi>
            {note.pinned && <span className="row-pin" role="img" aria-label={t.pinned}><Icon name="pin" size={18} /></span>}
          </h3>
          {text && <p dir="auto"><Marked text={text} words={words} /></p>}
          {shownTasks.length > 0 && (
            <ul className="row-tasks">
              {shownTasks.map((task, i) => (
                <li key={i} className={task.done ? 'done' : ''}><Icon name={task.done ? 'taskDone' : 'taskOpen'} size={20} /> <bdi><Marked text={task.text} words={words} /></bdi></li>
              ))}
              {tasks.length > shownTasks.length && <li className="rest">{t.moreTasks(tasks.length - shownTasks.length)}</li>}
            </ul>
          )}
          <div className="row-meta">
            <span>{shortDate(note.updatedAt, t, lang)}</span>
            {attached.map(({ type, count }) => (
              <span key={type} role="img" aria-label={`${t.attTypes[type]}: ${count}`} title={t.attTypes[type]}><Icon name={ATTACHMENT_ICONS[type]} size={18} /> {count}</span>
            ))}
            {showFolder && folder && <span><Icon name="folder" size={18} /> <bdi>{folder.name}</bdi></span>}
            {labels.map((l) => <bdi key={l.id} className="row-label" style={{ '--lc': labelColor(l) }}>#{l.name}</bdi>)}
          </div>
        </div>
        {link && <img className="row-image" src={previews.get(link.key).image} alt="" draggable="false" />}
      </article>
    </div>
  )
}
