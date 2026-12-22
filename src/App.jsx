import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import * as db from './db.js'
import { dictionaries } from './i18n.js'
import Icon from './components/Icon.jsx'
import NoteCard from './components/NoteCard.jsx'
import NoteEditor from './components/NoteEditor.jsx'
import LabelsDialog from './components/LabelsDialog.jsx'

const byUpdated = (a, b) => b.updatedAt.localeCompare(a.updatedAt)
const stored = (key, fallback) => localStorage.getItem(`notati.${key}`) ?? fallback

export default function App() {
  const [notes, setNotes] = useState([])
  const [labels, setLabels] = useState([])
  const [loaded, setLoaded] = useState(false)
  const [view, setView] = useState({ type: 'notes' })
  const [query, setQuery] = useState('')
  const [layout, setLayout] = useState(() => stored('layout', 'grid'))
  const [theme, setTheme] = useState(() =>
    stored('theme', matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'))
  const [lang, setLang] = useState(() => stored('lang', 'ar'))
  const [drawerOpen, setDrawerOpen] = useState(() => innerWidth > 900)
  const [editing, setEditing] = useState(null) // note object being edited
  const [labelsDialog, setLabelsDialog] = useState(false)
  const [snack, setSnack] = useState(null)
  const snackTimer = useRef()
  const t = dictionaries[lang]

  // Load from IndexedDB and purge trash older than 30 days.
  useEffect(() => {
    (async () => {
      const [n, l] = await Promise.all([db.getAll('notes'), db.getAll('labels')])
      const cutoff = Date.now() - db.TRASH_DAYS * 864e5
      const expired = n.filter((x) => x.trashed && x.trashedAt && Date.parse(x.trashedAt) < cutoff)
      if (expired.length) await db.removeMany('notes', expired.map((x) => x.id))
      const expiredIds = new Set(expired.map((x) => x.id))
      setNotes(n.filter((x) => !expiredIds.has(x.id)))
      setLabels(l.sort((a, b) => a.name.localeCompare(b.name)))
      setLoaded(true)
    })()
  }, [])

  useEffect(() => {
    document.documentElement.lang = lang
    document.documentElement.dir = lang === 'ar' ? 'rtl' : 'ltr'
    document.documentElement.dataset.theme = theme
    document.title = t.appName
    localStorage.setItem('notati.lang', lang)
    localStorage.setItem('notati.theme', theme)
    localStorage.setItem('notati.layout', layout)
  }, [lang, theme, layout, t.appName])

  const showSnack = useCallback((msg, undo) => {
    clearTimeout(snackTimer.current)
    setSnack({ msg, undo })
    snackTimer.current = setTimeout(() => setSnack(null), 5000)
  }, [])

  const saveNote = useCallback(async (note, { touch = true } = {}) => {
    const next = touch ? { ...note, updatedAt: new Date().toISOString(), deviceId: db.getDeviceId() } : note
    setNotes((prev) => {
      const i = prev.findIndex((x) => x.id === next.id)
      if (i === -1) return [...prev, next]
      const copy = prev.slice()
      copy[i] = next
      return copy
    })
    await db.put('notes', next)
    return next
  }, [])

  const deleteForever = useCallback(async (ids) => {
    setNotes((prev) => prev.filter((x) => !ids.includes(x.id)))
    await db.removeMany('notes', ids)
  }, [])

  // Actions shared by cards and the editor. Each one offers undo where Keep does.
  const actions = useMemo(() => ({
    togglePin: (n) => saveNote({ ...n, pinned: !n.pinned, archived: n.pinned ? n.archived : false }),
    setColor: (n, color) => saveNote({ ...n, color }),
    setLabels: (n, ids) => saveNote({ ...n, labels: ids }),
    archive: (n) => {
      const archived = !n.archived
      saveNote({ ...n, archived, pinned: archived ? false : n.pinned })
      showSnack(archived ? t.noteArchived : t.noteUnarchived, () => saveNote(n, { touch: false }))
    },
    trash: (n) => {
      saveNote({ ...n, trashed: true, trashedAt: new Date().toISOString(), pinned: false })
      showSnack(t.noteTrashed, () => saveNote(n, { touch: false }))
    },
    restore: (n) => {
      saveNote({ ...n, trashed: false, trashedAt: null })
      showSnack(t.noteRestored, () => saveNote(n, { touch: false }))
    },
    deleteForever: (n) => {
      if (confirm(t.deleteForeverConfirm)) deleteForever([n.id])
    },
  }), [saveNote, deleteForever, showSnack, t])

  // Labels
  const createLabel = async (name) => {
    const label = { id: crypto.randomUUID(), name }
    setLabels((prev) => [...prev, label].sort((a, b) => a.name.localeCompare(b.name)))
    await db.put('labels', label)
    return label
  }
  const renameLabel = async (id, name) => {
    const label = { id, name }
    setLabels((prev) => prev.map((l) => (l.id === id ? label : l)).sort((a, b) => a.name.localeCompare(b.name)))
    await db.put('labels', label)
  }
  const deleteLabel = async (id) => {
    setLabels((prev) => prev.filter((l) => l.id !== id))
    await db.remove('labels', id)
    for (const n of notes.filter((x) => x.labels.includes(id))) {
      await saveNote({ ...n, labels: n.labels.filter((x) => x !== id) }, { touch: false })
    }
    if (view.type === 'label' && view.labelId === id) setView({ type: 'notes' })
  }

  const labelName = useMemo(() => Object.fromEntries(labels.map((l) => [l.id, l.name])), [labels])

  // What the current view shows.
  const q = query.trim().toLowerCase()
  const visible = useMemo(() => {
    let list
    if (q) {
      list = notes.filter((n) => !n.trashed && (
        n.title.toLowerCase().includes(q) || n.body.toLowerCase().includes(q) ||
        n.labels.some((id) => labelName[id]?.toLowerCase().includes(q))))
    } else if (view.type === 'archive') list = notes.filter((n) => n.archived && !n.trashed)
    else if (view.type === 'trash') list = notes.filter((n) => n.trashed)
    else if (view.type === 'label') list = notes.filter((n) => !n.trashed && n.labels.includes(view.labelId))
    else list = notes.filter((n) => !n.archived && !n.trashed)
    return list.sort(byUpdated)
  }, [notes, view, q, labelName])

  const showSections = !q && (view.type === 'notes' || view.type === 'label')
  const pinned = showSections ? visible.filter((n) => n.pinned) : []
  const others = showSections ? visible.filter((n) => !n.pinned) : visible

  const emptyText = q ? t.emptySearch
    : view.type === 'archive' ? t.emptyArchive
    : view.type === 'trash' ? t.emptyTrashView
    : view.type === 'label' ? t.emptyLabel : t.emptyNotes
  const emptyIcon = q ? 'search' : view.type === 'archive' ? 'archive' : view.type === 'trash' ? 'trash' : view.type === 'label' ? 'label' : 'note'

  const heading = view.type === 'archive' ? t.archive : view.type === 'trash' ? t.trash
    : view.type === 'label' ? labelName[view.labelId] : t.appName

  const go = (v) => {
    setView(v)
    setQuery('')
    if (innerWidth <= 900) setDrawerOpen(false)
  }

  const newNote = () => setEditing(db.newNote(view.type === 'label' ? { labels: [view.labelId] } : {}))

  const closeEditor = async (draft) => {
    setEditing(null)
    const original = notes.find((n) => n.id === draft.id)
    const isEmpty = !draft.title.trim() && !draft.body.trim()
    if (!original) {
      if (!isEmpty) await saveNote(draft)
      return
    }
    const changed = ['title', 'body', 'color', 'pinned', 'archived'].some((k) => draft[k] !== original[k]) ||
      draft.labels.join() !== original.labels.join()
    if (changed) await saveNote(draft)
  }

  // Archive / trash / restore from inside the editor: close it, then apply to the edited draft.
  const editorAction = (kind, draft) => {
    setEditing(null)
    const isNew = !notes.some((n) => n.id === draft.id)
    if (isNew && !draft.title.trim() && !draft.body.trim()) return
    actions[kind](draft)
  }

  const cardProps = { labelName, t, actions, inTrash: view.type === 'trash', onOpen: setEditing }

  return (
    <div className={`app ${drawerOpen ? 'drawer-open' : ''}`}>
      <header className="topbar">
        <button className="icon-btn" onClick={() => setDrawerOpen((o) => !o)} title={t.menu} aria-label={t.menu}>
          <Icon name="menu" />
        </button>
        <div className="brand">
          <img src="./favicon.svg" alt="" width="30" height="30" />
          <span>{heading}</span>
        </div>
        <label className="search">
          <Icon name="search" size={20} />
          <input value={query} onChange={(e) => setQuery(e.target.value)} placeholder={t.searchPlaceholder} dir="auto" />
          {query && (
            <button className="icon-btn small" onClick={() => setQuery('')} aria-label={t.close}><Icon name="close" size={18} /></button>
          )}
        </label>
        <div className="topbar-actions">
          <button className="icon-btn" onClick={() => setLayout((l) => (l === 'grid' ? 'list' : 'grid'))}
            title={layout === 'grid' ? t.listView : t.gridView} aria-label={layout === 'grid' ? t.listView : t.gridView}>
            <Icon name={layout === 'grid' ? 'list' : 'grid'} />
          </button>
          <button className="icon-btn" onClick={() => setTheme((x) => (x === 'dark' ? 'light' : 'dark'))}
            title={theme === 'dark' ? t.lightMode : t.darkMode} aria-label={theme === 'dark' ? t.lightMode : t.darkMode}>
            <Icon name={theme === 'dark' ? 'sun' : 'moon'} />
          </button>
          <button className="lang-btn" onClick={() => setLang((x) => (x === 'ar' ? 'en' : 'ar'))}>
            <Icon name="globe" size={18} /> {t.language}
          </button>
        </div>
      </header>

      <div className="scrim" onClick={() => setDrawerOpen(false)} />
      <nav className="drawer">
        <DrawerItem icon="note" label={t.notes} active={view.type === 'notes'} onClick={() => go({ type: 'notes' })} />
        {labels.length > 0 && <div className="drawer-heading">{t.labels}</div>}
        {labels.map((l) => (
          <DrawerItem key={l.id} icon="label" label={l.name}
            active={view.type === 'label' && view.labelId === l.id} onClick={() => go({ type: 'label', labelId: l.id })} />
        ))}
        <DrawerItem icon="edit" label={t.editLabels} onClick={() => setLabelsDialog(true)} />
        <DrawerItem icon="archive" label={t.archive} active={view.type === 'archive'} onClick={() => go({ type: 'archive' })} />
        <DrawerItem icon="trash" label={t.trash} active={view.type === 'trash'} onClick={() => go({ type: 'trash' })} />
        <div className="drawer-foot">{t.alpha}</div>
      </nav>

      <main className={`content layout-${layout}`}>
        {view.type !== 'trash' && view.type !== 'archive' && !q && (
          <button className="composer" onClick={newNote}>{t.takeNote}</button>
        )}
        {view.type === 'trash' && !q && (
          <div className="trash-bar">
            <span>{t.trashNotice}</span>
            {visible.length > 0 && (
              <button className="text-btn" onClick={() => confirm(t.emptyTrashConfirm) && deleteForever(visible.map((n) => n.id))}>
                {t.emptyTrash}
              </button>
            )}
          </div>
        )}

        {loaded && visible.length === 0 && (
          <div className="empty"><Icon name={emptyIcon} size={96} /><p>{emptyText}</p></div>
        )}

        {pinned.length > 0 && (
          <>
            <h2 className="section-title">{t.pinned}</h2>
            <NoteList notes={pinned} layout={layout} {...cardProps} />
            {others.length > 0 && <h2 className="section-title">{t.others}</h2>}
          </>
        )}
        <NoteList notes={others} layout={layout} {...cardProps} />
      </main>

      {view.type !== 'trash' && (
        <button className="fab" onClick={newNote} aria-label={t.newNote} title={t.newNote}><Icon name="plus" size={28} /></button>
      )}

      {editing && (
        <NoteEditor key={editing.id} note={editing} labels={labels} t={t} onClose={closeEditor}
          onCreateLabel={createLabel} onAction={editorAction} isNew={!notes.some((n) => n.id === editing.id)} />
      )}
      {labelsDialog && (
        <LabelsDialog labels={labels} t={t} onClose={() => setLabelsDialog(false)}
          onCreate={createLabel} onRename={renameLabel} onDelete={deleteLabel} />
      )}
      {snack && (
        <div className="snackbar" role="status">
          <span>{snack.msg}</span>
          {snack.undo && (
            <button className="text-btn" onClick={() => { snack.undo(); setSnack(null) }}>{t.undo}</button>
          )}
        </div>
      )}
    </div>
  )
}

function DrawerItem({ icon, label, active, onClick }) {
  return (
    <button className={`drawer-item ${active ? 'active' : ''}`} onClick={onClick}>
      <Icon name={icon} /> <span dir="auto">{label}</span>
    </button>
  )
}

function NoteList({ notes, layout, ...props }) {
  if (!notes.length) return null
  return (
    <div className={layout === 'grid' ? 'notes-grid' : 'notes-list'}>
      {notes.map((n) => <NoteCard key={n.id} note={n} {...props} />)}
    </div>
  )
}
