import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import * as db from './db.js'
import { deleteFiles } from './attachments.js'
import { dictionaries } from './i18n.js'
import Icon from './components/Icon.jsx'
import NoteCard from './components/NoteCard.jsx'
import NoteEditor from './components/NoteEditor.jsx'
import NamesDialog from './components/NamesDialog.jsx'
import SearchPanel from './components/SearchPanel.jsx'
import { folderIcon, labelColor, folderTheme, applyFonts, DEFAULT_FONTS, SORTS, sorters } from './meta.js'
import SettingsDialog from './components/SettingsDialog.jsx'
import { flattenTree, childrenMap, ancestors } from './folders.js'
import { useSync } from './sync/useSync.js'
import { recordNoteDeletion, recordCollectionChange } from './sync/engine.js'
import { recordFileDeletion } from './sync/files.js'
import SyncButton from './components/SyncButton.jsx'
import { useBack } from './back.js'
import { setBarsTheme } from './native.js'

const byName = (a, b) => a.name.localeCompare(b.name)
const stored = (key, fallback) => localStorage.getItem(`notati.${key}`) ?? fallback
const attIds = (notes) => notes.flatMap((n) => n.attachments.map((a) => a.id))

export default function App() {
  const [notes, setNotes] = useState([])
  const [labels, setLabels] = useState([])
  const [folders, setFolders] = useState([])
  const [loaded, setLoaded] = useState(false)
  const [view, setView] = useState({ type: 'inbox' })
  const [query, setQuery] = useState('')
  const [scope, setScope] = useState('all') // where the typed text is matched
  const [filters, setFilters] = useState({}) // { labelId, folderId ('inbox' or id), attType }
  const [searchFocus, setSearchFocus] = useState(false)
  const [layout, setLayout] = useState(() => stored('layout', 'grid'))
  const [sort, setSort] = useState(() => stored('sort', 'updated'))
  const [sortOpen, setSortOpen] = useState(false)
  const [collapsed, setCollapsed] = useState(() => new Set(JSON.parse(stored('collapsed', '[]')))) // folder ids and 'sec:folders' / 'sec:labels'
  const toggleCollapsed = (key) => setCollapsed((prev) => {
    const next = new Set(prev)
    if (next.has(key)) next.delete(key); else next.add(key)
    localStorage.setItem('notati.collapsed', JSON.stringify([...next]))
    return next
  })
  const [fonts, setFonts] = useState(() => ({ ...DEFAULT_FONTS, ...JSON.parse(stored('fonts', '{}')) }))
  const [theme, setTheme] = useState(() =>
    stored('theme', matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'))
  const [lang, setLang] = useState(() => stored('lang', 'ar'))
  const [drawerOpen, setDrawerOpen] = useState(() => innerWidth > 900)
  const [editing, setEditing] = useState(null) // note object being edited
  const [dialog, setDialog] = useState(null) // 'labels' | 'folders'
  const [snack, setSnack] = useState(null)
  const snackTimer = useRef()
  const t = dictionaries[lang]

  // Reload whatever the sync brought in from OneDrive.
  const reloadFromDb = useCallback(async (changed) => {
    if (changed.notes) setNotes(await db.getAll('notes'))
    if (changed.labels) setLabels((await db.getAll('labels')).sort(byName))
    if (changed.folders) setFolders((await db.getAll('folders')).sort(byName))
  }, [])
  const sync = useSync({ lang, onChanged: reloadFromDb })
  const { requestSync } = sync

  // Load from IndexedDB, migrate alpha 0.1 notes, and purge trash older than 30 days.
  useEffect(() => {
    (async () => {
      navigator.storage?.persist?.() // ask the browser not to evict attachments
      const [n, l, f] = await Promise.all([db.getAll('notes'), db.getAll('labels'), db.getAll('folders')])
      const cutoff = Date.now() - db.TRASH_DAYS * 864e5
      const expired = n.filter((x) => x.trashed && x.trashedAt && Date.parse(x.trashedAt) < cutoff)
      if (expired.length) {
        await recordNoteDeletion(expired)
        await db.removeMany('notes', expired.map((x) => x.id))
        await deleteFiles(attIds(expired))
        await recordFileDeletion(expired.flatMap((x) => x.attachments))
      }
      const expiredIds = new Set(expired.map((x) => x.id))
      const kept = []
      for (const note of n.filter((x) => !expiredIds.has(x.id))) {
        const migrated = db.migrateNote(note)
        if (migrated) await db.put('notes', migrated)
        kept.push(migrated || note)
      }
      setNotes(kept)
      setLabels(l.sort(byName))
      setFolders(f.sort(byName))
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
    localStorage.setItem('notati.sort', sort)
    setBarsTheme(theme)
  }, [lang, theme, layout, sort, t.appName])

  useEffect(() => {
    if (!sortOpen) return
    const close = () => setSortOpen(false)
    addEventListener('click', close)
    return () => removeEventListener('click', close)
  }, [sortOpen])

  useEffect(() => {
    applyFonts(fonts.ar, fonts.en)
    localStorage.setItem('notati.fonts', JSON.stringify(fonts))
  }, [fonts])

  const showSnack = useCallback((msg, undo) => {
    clearTimeout(snackTimer.current)
    setSnack({ msg, undo })
    snackTimer.current = setTimeout(() => setSnack(null), 5000)
  }, [])

  const saveNote = useCallback(async (note, { touch = true } = {}) => {
    const base = touch ? { ...note, updatedAt: new Date().toISOString(), deviceId: db.getDeviceId() } : note
    const next = { ...base, _dirty: true }
    setNotes((prev) => {
      const i = prev.findIndex((x) => x.id === next.id)
      if (i === -1) return [...prev, next]
      const copy = prev.slice()
      copy[i] = next
      return copy
    })
    await db.putNote(next)
    requestSync()
    return next
  }, [requestSync])

  // Attachment bytes can be shared by a note and its conflict copy: only delete those no other note uses,
  // here and (on the next sync) in OneDrive.
  const deleteUnusedFiles = useCallback(async (atts, exceptNoteIds) => {
    const used = new Set(attIds((await db.getAll('notes')).filter((n) => !exceptNoteIds.includes(n.id))))
    const unused = atts.filter((a) => !used.has(a.id))
    await deleteFiles(unused.map((a) => a.id))
    await recordFileDeletion(unused)
  }, [])

  const deleteForever = useCallback(async (list) => {
    const ids = list.map((n) => n.id)
    setNotes((prev) => prev.filter((x) => !ids.includes(x.id)))
    await recordNoteDeletion(list)
    const stored = (await Promise.all(ids.map((id) => db.get('notes', id)))).filter(Boolean) // has the latest upload state
    await db.removeMany('notes', ids)
    await deleteUnusedFiles(stored.flatMap((n) => n.attachments), ids)
    requestSync()
  }, [deleteUnusedFiles, requestSync])

  // Actions shared by cards and the editor. Each one offers undo where Keep does.
  const actions = useMemo(() => ({
    togglePin: (n) => saveNote({ ...n, pinned: !n.pinned, archived: n.pinned ? n.archived : false }),
    setColor: (n, color) => saveNote({ ...n, color }),
    move: (n, folderId) => saveNote({ ...n, folderId }),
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
      if (confirm(t.deleteForeverConfirm)) deleteForever([n])
    },
  }), [saveNote, deleteForever, showSnack, t])

  // Labels and folders share the same {id, name} shape and dialog.
  const namedStore = (store, setter, defaults) => ({
    create: async (name, extra = {}) => {
      const item = { id: crypto.randomUUID(), name, ...defaults, ...extra, updatedAt: new Date().toISOString() }
      setter((prev) => [...prev, item].sort(byName))
      await db.put(store, item)
      await recordCollectionChange(store)
      requestSync()
      return item
    },
    update: async (id, patch) => {
      let next
      setter((prev) => prev.map((x) => (x.id === id ? (next = { ...x, ...patch, updatedAt: new Date().toISOString() }) : x)).sort(byName))
      if (next) { await db.put(store, next); await recordCollectionChange(store); requestSync() }
    },
  })
  const labelOps = namedStore('labels', setLabels, { color: 'gray' })
  const folderOps = namedStore('folders', setFolders, { icon: 'folder', parentId: null })

  const deleteLabel = async (id) => {
    setLabels((prev) => prev.filter((l) => l.id !== id))
    await db.remove('labels', id)
    await recordCollectionChange('labels', id)
    for (const n of notes.filter((x) => x.labels.includes(id))) {
      await saveNote({ ...n, labels: n.labels.filter((x) => x !== id) }, { touch: false })
    }
    if (view.type === 'label' && view.labelId === id) setView({ type: 'inbox' })
  }
  // Deleting a folder moves its subfolders and notes up one level (top-level folders send notes to the Inbox).
  const deleteFolder = async (id) => {
    const parentId = folders.find((f) => f.id === id)?.parentId ?? null
    const children = folders.filter((f) => f.parentId === id).map((f) => ({ ...f, parentId, updatedAt: new Date().toISOString() }))
    setFolders((prev) => prev.filter((f) => f.id !== id).map((f) => children.find((c) => c.id === f.id) || f))
    await db.remove('folders', id)
    for (const c of children) await db.put('folders', c)
    await recordCollectionChange('folders', id)
    for (const n of notes.filter((x) => x.folderId === id)) {
      await saveNote({ ...n, folderId: parentId }, { touch: false })
    }
    if (view.type === 'folder' && view.folderId === id) setView(parentId ? { type: 'folder', folderId: parentId } : { type: 'inbox' })
  }

  const labelName = useMemo(() => Object.fromEntries(labels.map((l) => [l.id, l.name])), [labels])
  const labelById = useMemo(() => Object.fromEntries(labels.map((l) => [l.id, l])), [labels])
  const folderById = useMemo(() => Object.fromEntries(folders.map((f) => [f.id, f])), [folders])
  const folderName = useMemo(() => Object.fromEntries(folders.map((f) => [f.id, f.name])), [folders])

  // What the current view shows.
  const q = query.trim().toLowerCase()
  const hasFilters = Object.values(filters).some(Boolean)
  const searching = !!q || hasFilters
  const searchOpen = searching || searchFocus
  const visible = useMemo(() => {
    const live = (n) => !n.trashed
    let list
    if (searching) {
      const has = (s) => !!s && s.toLowerCase().includes(q)
      const match = {
        text: (n) => has(n.title) || has(n.text),
        label: (n) => n.labels.some((id) => has(labelName[id])),
        folder: (n) => has(folderName[n.folderId]) || (!folderName[n.folderId] && has(t.inbox)),
        attachment: (n) => n.attachments.some((a) => has(a.name)),
      }
      match.all = (n) => match.text(n) || match.label(n) || match.folder(n) || match.attachment(n)
      list = notes.filter((n) => live(n) &&
        (!filters.labelId || n.labels.includes(filters.labelId)) &&
        (!filters.folderId || (filters.folderId === 'inbox' ? !folderName[n.folderId] : n.folderId === filters.folderId)) &&
        (!filters.attType || n.attachments.some((a) => a.type === filters.attType)) &&
        (!q || match[scope](n)))
    } else if (searchOpen) list = []
    else if (view.type === 'archive') list = notes.filter((n) => n.archived && live(n))
    else if (view.type === 'trash') list = notes.filter((n) => n.trashed)
    else if (view.type === 'label') list = notes.filter((n) => live(n) && n.labels.includes(view.labelId))
    else if (view.type === 'folder') list = notes.filter((n) => live(n) && !n.archived && n.folderId === view.folderId)
    else list = notes.filter((n) => live(n) && !n.archived && !folderName[n.folderId])
    return list.sort(sorters[sort] || sorters.updated)
  }, [notes, view, q, scope, filters, searching, searchOpen, labelName, folderName, t.inbox, sort])

  const clearSearch = () => { setQuery(''); setFilters({}); setScope('all'); setSearchFocus(false) }

  // Escape closes search from anywhere in the panel (the editor handles its own Escape).
  useEffect(() => {
    if (!searchOpen || editing || dialog) return
    const onKey = (e) => { if (e.key === 'Escape') { clearSearch(); document.activeElement?.blur() } }
    addEventListener('keydown', onKey)
    return () => removeEventListener('keydown', onKey)
  }, [searchOpen, editing, dialog])

  // Android's back button undoes one step at a time: dialog or menu, search, drawer, then back to the Inbox.
  const narrow = innerWidth <= 900
  useBack(view.type !== 'inbox', () => setView({ type: 'inbox' }))
  useBack(drawerOpen && narrow, () => setDrawerOpen(false))
  useBack(searchOpen, clearSearch)
  useBack(sortOpen, () => setSortOpen(false))
  useBack(!!dialog, () => setDialog(null))

  const counts = useMemo(() => {
    const c = { inbox: 0 }
    for (const n of notes) {
      if (n.trashed || n.archived) continue
      if (folderName[n.folderId]) c[n.folderId] = (c[n.folderId] || 0) + 1
      else c.inbox++
    }
    return c
  }, [notes, folderName])

  const showSections = !searchOpen && ['inbox', 'folder', 'label'].includes(view.type)
  const pinned = showSections ? visible.filter((n) => n.pinned) : []
  const others = showSections ? visible.filter((n) => !n.pinned) : visible

  const emptyState = searchOpen ? ['search', t.emptySearch]
    : { archive: ['archive', t.emptyArchive], trash: ['trash', t.emptyTrashView], label: ['label', t.emptyLabel],
        folder: ['folder', t.emptyFolder], inbox: ['inbox', t.emptyInbox] }[view.type]

  const heading = { archive: t.archive, trash: t.trash, label: labelName[view.labelId],
    folder: folderName[view.folderId], inbox: t.inbox }[view.type]

  const go = (v) => {
    setView(v)
    clearSearch()
    if (innerWidth <= 900) setDrawerOpen(false)
  }

  const newNote = () => setEditing(db.newNote({
    labels: view.type === 'label' ? [view.labelId] : [],
    folderId: view.type === 'folder' ? view.folderId : null,
  }))

  const isEmpty = (n) => !n.title.trim() && !n.text.trim() && !n.attachments.length

  // Save the editor's draft if it differs from the stored note. Also used while the editor stays open.
  const commitDraft = async (draft) => {
    const original = notes.find((n) => n.id === draft.id)
    if (!original) {
      if (!isEmpty(draft)) await saveNote(draft)
      return
    }
    // Attachments removed in the editor are deleted from the device when the note is saved.
    const keep = new Set(draft.attachments.map((a) => a.id))
    const stored = (await db.get('notes', draft.id)) || original
    await deleteUnusedFiles(stored.attachments.filter((a) => !keep.has(a.id)), [draft.id])
    const changed = ['title', 'body', 'color', 'pinned', 'archived', 'folderId'].some((k) => draft[k] !== original[k]) ||
      draft.labels.join() !== original.labels.join() ||
      draft.attachments.map((a) => a.id).join() !== original.attachments.map((a) => a.id).join()
    if (changed) await saveNote(draft)
  }

  const closeEditor = (draft) => {
    setEditing(null)
    return commitDraft(draft)
  }

  // Archive / trash / restore from inside the editor: close it, then apply to the edited draft.
  const editorAction = (kind, draft) => {
    setEditing(null)
    const isNew = !notes.some((n) => n.id === draft.id)
    if (isNew && isEmpty(draft)) return
    actions[kind](draft)
  }

  // A folder's theme recolours the page while that folder is open.
  const openFolder = !searchOpen && view.type === 'folder' ? folderById[view.folderId] : null
  const th = openFolder && [openFolder, ...ancestors(openFolder, folderById).reverse()].map(folderTheme).find(Boolean)
  const themeStyle = th ? {
    '--accent': theme === 'dark' ? th.darkAccent : th.accent,
    '--bg': theme === 'dark' ? th.dark : th.light,
    '--accent-soft': `color-mix(in srgb, ${theme === 'dark' ? th.darkAccent : th.accent} 20%, ${theme === 'dark' ? th.dark : th.light})`,
  } : undefined

  const cardProps = {
    labelById, folderById, folders, t, lang, actions, onOpen: setEditing,
    inTrash: !searchOpen && view.type === 'trash', showFolder: searchOpen || view.type === 'label' || view.type === 'archive',
  }

  return (
    <div className={`app ${drawerOpen ? 'drawer-open' : ''} ${th ? 'themed' : ''}`} style={themeStyle}>
      <header className="topbar">
        <button className="icon-btn" onClick={() => setDrawerOpen((o) => !o)} title={t.menu} aria-label={t.menu}>
          <Icon name="menu" />
        </button>
        <div className="brand">
          <img src="./favicon.svg" alt="" width="30" height="30" />
          <span dir="auto">{heading}</span>
        </div>
        <label className="search">
          <Icon name="search" size={20} />
          <input value={query} onChange={(e) => setQuery(e.target.value)} placeholder={t.searchPlaceholder} dir="auto"
            onFocus={() => setSearchFocus(true)} />
          {searchOpen && (
            <button className="icon-btn small" onClick={clearSearch} aria-label={t.close}><Icon name="close" size={18} /></button>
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
          <SyncButton sync={sync} t={t} lang={lang} onOpenSettings={() => setDialog('settings')} />
          <button className="icon-btn" onClick={() => setDialog('settings')} title={t.settings} aria-label={t.settings}>
            <Icon name="settings" />
          </button>
        </div>
      </header>

      <div className="scrim" onClick={() => setDrawerOpen(false)} />
      <nav className="drawer" aria-label={t.menu}>
        <div className="drawer-scroll">
          <NavItem icon="inbox" label={t.inbox} count={counts.inbox} active={view.type === 'inbox'} onClick={() => go({ type: 'inbox' })} />

          <NavSection icon="folder" title={t.folders} open={!collapsed.has('sec:folders')} onToggle={() => toggleCollapsed('sec:folders')}
            onEdit={() => setDialog('folders')} editLabel={t.editFolders} t={t}>
            {flattenTree(folders, collapsed).map(({ folder: f, depth, hasChildren }) => (
              <NavItem key={f.id} icon={folderIcon(f)} color={folderTheme(f)?.[theme === 'dark' ? 'darkAccent' : 'accent']} label={f.name}
                count={counts[f.id]} depth={depth} expander={hasChildren ? { open: !collapsed.has(f.id), toggle: () => toggleCollapsed(f.id), t } : null}
                active={view.type === 'folder' && view.folderId === f.id} onClick={() => go({ type: 'folder', folderId: f.id })} />
            ))}
            {!folders.length && <NavItem muted icon="plus" label={t.newFolder} onClick={() => setDialog('folders')} />}
          </NavSection>

          <NavSection icon="label" title={t.labels} open={!collapsed.has('sec:labels')} onToggle={() => toggleCollapsed('sec:labels')}
            onEdit={() => setDialog('labels')} editLabel={t.editLabels} t={t}>
            {labels.map((l) => (
              <NavItem key={l.id} icon="label" color={labelColor(l)} label={l.name}
                active={view.type === 'label' && view.labelId === l.id} onClick={() => go({ type: 'label', labelId: l.id })} />
            ))}
            {!labels.length && <NavItem muted icon="plus" label={t.createLabel} onClick={() => setDialog('labels')} />}
          </NavSection>
        </div>

        <div className="drawer-bottom">
          <NavItem icon="archive" label={t.archive} active={view.type === 'archive'} onClick={() => go({ type: 'archive' })} />
          <NavItem icon="trash" label={t.trash} active={view.type === 'trash'} onClick={() => go({ type: 'trash' })} />
          <div className="drawer-foot">{t.alpha}</div>
        </div>
      </nav>

      <main className={`content layout-${layout}`}>
        {searchOpen && (
          <SearchPanel t={t} scope={scope} setScope={setScope} filters={filters} setFilters={setFilters}
            labels={labels} folders={folders} query={q} count={searching ? visible.length : null} />
        )}
        {view.type !== 'trash' && view.type !== 'archive' && !searchOpen && (
          <button className="composer" onClick={newNote}>{t.takeNote}</button>
        )}
        {view.type === 'trash' && !searchOpen && (
          <div className="trash-bar">
            <span>{t.trashNotice}</span>
            {visible.length > 0 && (
              <button className="text-btn" onClick={() => confirm(t.emptyTrashConfirm) && deleteForever(visible)}>
                {t.emptyTrash}
              </button>
            )}
          </div>
        )}

        {openFolder && (childrenMap(folders).get(openFolder.id) || []).length > 0 && (
          <div className="subfolders">
            {childrenMap(folders).get(openFolder.id).map((f) => (
              <button key={f.id} className="filter-chip" onClick={() => go({ type: 'folder', folderId: f.id })} dir="auto">
                <Icon name={folderIcon(f)} size={16} /> {f.name}
                {counts[f.id] > 0 && <span className="count">{counts[f.id]}</span>}
              </button>
            ))}
          </div>
        )}
        {!searchOpen && view.type !== 'trash' && visible.length > 1 && (
          <div className="view-bar">
            <div className="sort-wrap">
              <button className="sort-btn" onClick={(e) => { e.stopPropagation(); setSortOpen((o) => !o) }} aria-expanded={sortOpen}>
                <Icon name="sort" size={18} /> {t.sorts[sort]}
              </button>
              {sortOpen && (
                <div className="popover sort-menu" role="menu" onMouseLeave={() => setSortOpen(false)}>
                  {SORTS.map((k) => (
                    <button key={k} role="menuitemradio" aria-checked={sort === k} className={`picker-row ${sort === k ? 'selected' : ''}`}
                      onClick={() => { setSort(k); setSortOpen(false) }}>
                      <span>{t.sorts[k]}</span>{sort === k && <Icon name="check" size={16} />}
                    </button>
                  ))}
                </div>
              )}
            </div>
          </div>
        )}
        {loaded && visible.length === 0 && (searching || !searchOpen) && (
          <div className="empty"><Icon name={emptyState[0]} size={96} /><p>{emptyState[1]}</p></div>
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
        <NoteEditor key={editing.id} note={editing} labels={labels} folders={folders} t={t} lang={lang} onClose={closeEditor} onAutosave={commitDraft}
          onCreateLabel={labelOps.create} onAction={editorAction} isNew={!notes.some((n) => n.id === editing.id)} />
      )}
      {dialog === 'labels' && (
        <NamesDialog items={labels} title={t.editLabels} createPlaceholder={t.createLabel} deleteConfirm={t.deleteLabelConfirm}
          t={t} onClose={() => setDialog(null)} onCreate={labelOps.create} onUpdate={labelOps.update} onDelete={deleteLabel} kind="label" />
      )}
      {dialog === 'settings' && (
        <SettingsDialog t={t} theme={theme} setTheme={setTheme} lang={lang} setLang={setLang}
          fonts={fonts} setFonts={setFonts} sync={sync} onClose={() => setDialog(null)} />
      )}
      {dialog === 'folders' && (
        <NamesDialog items={folders} title={t.editFolders} createPlaceholder={t.createFolder} deleteConfirm={t.deleteFolderConfirm}
          t={t} onClose={() => setDialog(null)} onCreate={folderOps.create} onUpdate={folderOps.update} onDelete={deleteFolder} kind="folder" />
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

function NavSection({ icon, title, open, onToggle, onEdit, editLabel, t, children }) {
  return (
    <section className="nav-section">
      <div className="nav-section-head">
        <span className="nav-section-title"><Icon name={icon} size={16} /> {title}</span>
        <button className="icon-btn tiny" onClick={onEdit} title={editLabel} aria-label={editLabel}><Icon name="edit" size={14} /></button>
        <button className="icon-btn tiny" onClick={onToggle} aria-expanded={open}
          title={open ? t.collapse : t.expand} aria-label={`${open ? t.collapse : t.expand} ${title}`}>
          <Icon name={open ? 'minus' : 'plus'} size={16} />
        </button>
      </div>
      {open && <div className="nav-section-body">{children}</div>}
    </section>
  )
}

function NavItem({ icon, label, active, onClick, count, color, depth = 0, expander, muted }) {
  return (
    <div className={`nav-item ${active ? 'active' : ''} ${muted ? 'muted' : ''} ${depth ? 'nested' : ''}`} style={{ '--depth': depth }}>
      <button className="nav-main" onClick={onClick} aria-current={active ? 'page' : undefined}>
        <span className="nav-icon" style={color ? { color } : undefined}><Icon name={icon} size={19} /></span>
        <span className="nav-label" dir="auto">{label}</span>
        {count > 0 && <span className="nav-count">{count}</span>}
      </button>
      {expander && (
        <button className="expander" onClick={expander.toggle} aria-expanded={expander.open}
          aria-label={expander.open ? expander.t.collapse : expander.t.expand}>
          <Icon name={expander.open ? 'chevronDown' : 'chevron'} size={16} />
        </button>
      )}
    </div>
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
