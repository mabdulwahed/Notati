import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import * as db from './db.js'
import { addFiles, deleteFiles, freeKeptDownloads } from './attachments.js'
import { dictionaries } from './i18n.js'
import Icon from './components/Icon.jsx'
import NoteCard from './components/NoteCard.jsx'
import NoteEditor from './components/NoteEditor.jsx'
import ItemDialog from './components/ItemDialog.jsx'
import SearchPanel from './components/SearchPanel.jsx'
import { folderIcon, labelColor, folderTheme, applyFonts, loadFonts, adoptRows, PREVIEWS, SORTS, sorters } from './meta.js'
import { groupByDate } from './dates.js'
import ViewMenu from './components/ViewMenu.jsx'
import ShareFolderDialog from './components/ShareFolderDialog.jsx'
import SettingsDialog from './components/SettingsDialog.jsx'
import { flattenTree, childrenMap, ancestors } from './folders.js'
import { TYPING, useSync } from './sync/useSync.js'
import { recordNoteDeletion, recordCollectionChange } from './sync/engine.js'
import { recordFileDeletion } from './sync/files.js'
import SyncButton from './components/SyncButton.jsx'
import SelectionBar from './components/SelectionBar.jsx'
import { matches, searchFields, searchWords } from './search.js'
import { useBack } from './back.js'
import { useLongPress } from './longPress.js'
import { listenForShares, pageTitle, setBarsTheme } from './native.js'
import { findLinks, textToHtml } from './links.js'
import { usePreviews } from './previews.js'
import { editorLeaving, growFrom } from './morph.js'
import { version } from '../package.json'

const byName = (a, b) => a.name.localeCompare(b.name)
const stored = (key, fallback) => localStorage.getItem(`notati.${key}`) ?? fallback
adoptRows()
const attIds = (notes) => notes.flatMap((n) => n.attachments.map((a) => a.id))

// What the editor can change in a note.
const changedFields = (a, b) => ['title', 'body', 'color', 'pinned', 'archived', 'folderId'].filter((k) => a[k] !== b[k])
  .concat(a.labels.join() === b.labels.join() ? [] : 'labels', attIds([a]).join() === attIds([b]).join() ? [] : 'attachments',
    a.hiddenLinks?.join() === b.hiddenLinks?.join() ? [] : 'hiddenLinks')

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
  const [layout, setLayout] = useState(() => stored('layout', 'list'))
  const [sort, setSort] = useState(() => stored('sort', 'updated'))
  const [preview, setPreview] = useState(() => (PREVIEWS.includes(stored('preview')) ? stored('preview') : 'short')) // how much of each note the list shows
  const [collapsed, setCollapsed] = useState(() => new Set(JSON.parse(stored('collapsed', '[]')))) // folder ids and 'sec:folders' / 'sec:labels'
  const toggleCollapsed = (key) => setCollapsed((prev) => {
    const next = new Set(prev)
    if (next.has(key)) next.delete(key); else next.add(key)
    localStorage.setItem('notati.collapsed', JSON.stringify([...next]))
    return next
  })
  const [fonts, setFonts] = useState(loadFonts)
  const [theme, setTheme] = useState(() =>
    stored('theme', matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'))
  const [lang, setLang] = useState(() => stored('lang', 'ar'))
  const [drawerOpen, setDrawerOpen] = useState(() => innerWidth > 900)
  const [editing, setEditing] = useState(null) // note object being edited
  const [dialog, setDialog] = useState(null) // 'settings', or { kind: 'folder' | 'label', id } where no id means a new one
  const [selectedIds, setSelectedIds] = useState(() => new Set()) // notes picked with a long press
  const [snack, setSnack] = useState(null)
  const snackTimer = useRef()
  const t = dictionaries[lang]

  const openDraft = useRef(null) // gives the open editor's draft
  const editBase = useRef(null) // the note as the open editor got it or last saved it
  const [editorKey, setEditorKey] = useState(0)
  const openNote = useCallback((note) => {
    editBase.current = note
    setEditorKey((k) => k + 1)
    setEditing(note)
  }, [])

  // Reload whatever the sync brought in from OneDrive.
  const reloadPreviews = useRef()
  const reloadFromDb = useCallback(async (changed) => {
    if (changed.previews) await reloadPreviews.current()
    if (changed.notes) {
      const list = await db.getAll('notes')
      setNotes(list)
      // An open note that was not edited here shows the new text.
      const draft = openDraft.current?.()
      const latest = draft && list.find((n) => n.id === draft.id)
      if (latest && !changedFields(editBase.current, draft).length && changedFields(editBase.current, latest).length) openNote(latest)
    }
    if (changed.labels) setLabels((await db.getAll('labels')).sort(byName))
    if (changed.folders) setFolders((await db.getAll('folders')).sort(byName))
  }, [openNote])
  const sync = useSync({ lang, onChanged: reloadFromDb })
  const { requestSync, flushSync } = sync
  const links = usePreviews(notes, requestSync)
  reloadPreviews.current = links.reloadPreviews

  useEffect(() => {
    if (sync.account && sync.lastSync) freeKeptDownloads().catch((e) => console.warn('freeing downloads failed', e))
  }, [sync.account, sync.lastSync])

  // Load from IndexedDB and migrate notes of the first alpha.
  useEffect(() => {
    (async () => {
      navigator.storage?.persist?.() // ask the browser not to evict attachments
      const [n, l, f] = await Promise.all([db.getAll('notes'), db.getAll('labels'), db.getAll('folders')])
      const kept = []
      for (const note of n) {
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
    localStorage.setItem('notati.preview', preview)
    setBarsTheme(theme)
  }, [lang, theme, layout, sort, preview, t.appName])

  useEffect(() => {
    applyFonts(fonts.ar, fonts.en)
    localStorage.setItem('notati.fonts', JSON.stringify(fonts))
  }, [fonts])

  const showSnack = useCallback((msg, undo) => {
    clearTimeout(snackTimer.current)
    setSnack({ msg, undo })
    snackTimer.current = setTimeout(() => setSnack(null), 5000)
  }, [])

  const saveNote = useCallback(async (note, { touch = true, syncDelay } = {}) => {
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
    requestSync(syncDelay)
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
    await db.removeVersions(ids)
    await deleteUnusedFiles(stored.flatMap((n) => n.attachments), ids)
    requestSync()
  }, [deleteUnusedFiles, requestSync])

  // Empty the trash of notes older than 30 days. With an account, only after a sync: one may have been restored elsewhere.
  const canPurge = loaded && (sync.status === 'off' || sync.fresh)
  useEffect(() => {
    if (!canPurge) return
    const cutoff = Date.now() - db.TRASH_DAYS * 864e5
    db.getAll('notes').then((list) => {
      const expired = list.filter((n) => n.trashed && n.trashedAt && Date.parse(n.trashedAt) < cutoff)
      if (expired.length) return deleteForever(expired)
    }).catch((e) => console.error('emptying the trash failed', e))
  }, [canPurge, deleteForever])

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
  const namedStore = (store, items, setter, defaults) => ({
    create: async (name, extra = {}) => {
      const item = { id: crypto.randomUUID(), name, ...defaults, ...extra, updatedAt: new Date().toISOString() }
      setter((prev) => [...prev, item].sort(byName))
      await db.put(store, item)
      await recordCollectionChange(store)
      requestSync()
      return item
    },
    update: async (id, patch) => {
      const item = items.find((x) => x.id === id)
      if (!item) return
      const next = { ...item, ...patch, updatedAt: new Date().toISOString() }
      setter((prev) => prev.map((x) => (x.id === id ? next : x)).sort(byName))
      await db.put(store, next)
      await recordCollectionChange(store)
      requestSync()
    },
  })
  const labelOps = namedStore('labels', labels, setLabels, { color: 'gray' })
  const folderOps = namedStore('folders', folders, setFolders, { icon: 'folder', parentId: null })

  const deleteLabel = async (id) => {
    if (view.type === 'label' && view.labelId === id) setView({ type: 'inbox' })
    setLabels((prev) => prev.filter((l) => l.id !== id))
    await db.remove('labels', id)
    await recordCollectionChange('labels', id)
    for (const n of notes.filter((x) => x.labels.includes(id))) {
      await saveNote({ ...n, labels: n.labels.filter((x) => x !== id) }, { touch: false })
    }
  }
  // Deleting a folder moves its subfolders and notes up one level (top-level folders send notes to the Inbox).
  const deleteFolder = async (id) => {
    const parentId = folders.find((f) => f.id === id)?.parentId ?? null
    if (view.type === 'folder' && view.folderId === id) setView(parentId ? { type: 'folder', folderId: parentId } : { type: 'inbox' })
    const children = folders.filter((f) => f.parentId === id).map((f) => ({ ...f, parentId, updatedAt: new Date().toISOString() }))
    setFolders((prev) => prev.filter((f) => f.id !== id).map((f) => children.find((c) => c.id === f.id) || f))
    await db.remove('folders', id)
    for (const c of children) await db.put('folders', c)
    await recordCollectionChange('folders', id)
    for (const n of notes.filter((x) => x.folderId === id)) {
      await saveNote({ ...n, folderId: parentId }, { touch: false })
    }
  }

  const labelName = useMemo(() => Object.fromEntries(labels.map((l) => [l.id, l.name])), [labels])
  const labelById = useMemo(() => Object.fromEntries(labels.map((l) => [l.id, l])), [labels])
  const folderById = useMemo(() => Object.fromEntries(folders.map((f) => [f.id, f])), [folders])
  const folderName = useMemo(() => Object.fromEntries(folders.map((f) => [f.id, f.name])), [folders])

  // The open folder or label can be deleted on another device.
  const viewGone = loaded && ((view.type === 'folder' && !folderById[view.folderId]) || (view.type === 'label' && !labelById[view.labelId]))
  useEffect(() => { if (viewGone) setView({ type: 'inbox' }) }, [viewGone])

  // What the current view shows.
  const q = query.trim()
  const hasFilters = Object.values(filters).some(Boolean)
  const searching = !!q || hasFilters
  const searchOpen = searching || searchFocus
  const visible = useMemo(() => {
    const live = (n) => !n.trashed
    let list
    if (searching) {
      const words = searchWords(q)
      const names = (n) => ({ labels: n.labels.map((id) => labelName[id] || ''), folder: folderName[n.folderId] || t.inbox })
      list = notes.filter((n) => live(n) &&
        (!filters.labelId || n.labels.includes(filters.labelId)) &&
        (!filters.folderId || (filters.folderId === 'inbox' ? !folderName[n.folderId] : n.folderId === filters.folderId)) &&
        (!filters.attType || n.attachments.some((a) => a.type === filters.attType)) &&
        (!q || matches(searchFields(n, names(n)), words, scope)))
    } else if (searchOpen) list = []
    else if (view.type === 'archive') list = notes.filter((n) => n.archived && live(n))
    else if (view.type === 'trash') list = notes.filter((n) => n.trashed)
    else if (view.type === 'label') list = notes.filter((n) => live(n) && n.labels.includes(view.labelId))
    else if (view.type === 'folder') list = notes.filter((n) => live(n) && !n.archived && n.folderId === view.folderId)
    else list = notes.filter((n) => live(n) && !n.archived && !folderName[n.folderId])
    return list.sort(sorters[sort] || sorters.updated)
  }, [notes, view, q, scope, filters, searching, searchOpen, labelName, folderName, t.inbox, sort])

  // Only notes on screen count as selected, so nothing out of sight is ever changed.
  const selected = visible.filter((n) => selectedIds.has(n.id))
  const selecting = selected.length > 0
  const clearSelection = () => setSelectedIds(new Set())
  const toggleSelected = (n) => setSelectedIds(() => {
    const next = new Set(selected.map((x) => x.id))
    if (next.has(n.id)) next.delete(n.id); else next.add(n.id)
    return next
  })
  useEffect(clearSelection, [view, searchOpen])

  // What each action in the selection bar changes in a note.
  const bulk = {
    pin: (pinned) => (n) => ({ pinned, archived: pinned ? false : n.archived }),
    color: (color) => () => ({ color }),
    move: (folderId) => () => ({ folderId }),
    archive: (archived) => (n) => ({ archived, pinned: archived ? false : n.pinned }),
    trash: () => () => ({ trashed: true, trashedAt: new Date().toISOString(), pinned: false }),
    restore: () => () => ({ trashed: false, trashedAt: null }),
  }
  const runOnSelected = async (kind, value) => {
    const before = selected
    if (kind === 'deleteForever') {
      if (!confirm(before.length === 1 ? t.deleteForeverConfirm : t.deleteSelectedConfirm)) return
      clearSelection()
      return deleteForever(before)
    }
    clearSelection()
    const change = bulk[kind](value)
    const done = t.bulkDone[kind === 'archive' && !value ? 'unarchive' : kind]
    if (done) showSnack(`${done}: ${t.noteCount(before.length)}`, () => before.forEach((n) => saveNote(n, { touch: false })))
    for (const n of before) await saveNote({ ...n, ...change(n) })
  }

  const clearSearch = () => { setQuery(''); setFilters({}); setScope('all'); setSearchFocus(false) }

  // Escape closes search from anywhere in the panel (the editor handles its own Escape).
  useEffect(() => {
    if ((!searchOpen && !selecting) || editing || dialog) return
    const onKey = (e) => { if (e.key !== 'Escape') return
      if (selecting) return clearSelection()
      clearSearch()
      document.activeElement?.blur() }
    addEventListener('keydown', onKey)
    return () => removeEventListener('keydown', onKey)
  }, [searchOpen, selecting, editing, dialog])

  // Android's back button undoes one step at a time: dialog or menu, search, drawer, then back to the Inbox.
  const narrow = innerWidth <= 900
  useBack(view.type !== 'inbox', () => setView({ type: 'inbox' }))
  useBack(drawerOpen && narrow, () => setDrawerOpen(false), view.type) // stays on top when a tap in the menu changes the view
  useBack(searchOpen, clearSearch)
  useBack(selecting, clearSelection)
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

  const dateField = sort.startsWith('created') ? 'createdAt' : 'updatedAt' // the date the list shows
  const groups = layout === 'list' && sort !== 'title' && groupByDate(others, dateField, t, lang)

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

  // A folder with subfolders opens and unfolds on the first tap, leaving the menu in place, and folds on the next one.
  const tapFolder = (f, hasChildren) => {
    if (!hasChildren) return go({ type: 'folder', folderId: f.id })
    const isOpen = !searchOpen && view.type === 'folder' && view.folderId === f.id
    if (isOpen || collapsed.has(f.id)) toggleCollapsed(f.id)
    if (!isOpen) { setView({ type: 'folder', folderId: f.id }); clearSearch() }
  }

  const createFolder = (name, extra) => {
    if (extra.parentId && collapsed.has(extra.parentId)) toggleCollapsed(extra.parentId) // show where it went
    return folderOps.create(name, extra)
  }

  const dialogItem = dialog?.id ? (dialog.kind === 'folder' ? folderById : labelById)[dialog.id] : undefined

  const freshId = useRef() // the note the + button made, dropped if it is left empty
  const newNote = (e) => {
    growFrom(e.currentTarget)
    const note = db.newNote({
      labels: view.type === 'label' ? [view.labelId] : [],
      folderId: view.type === 'folder' ? view.folderId : null,
    })
    freshId.current = note.id
    openNote(note)
  }

  const isEmpty = (n) => !n.title.trim() && !n.text.trim() && !n.attachments.length

  // Save what was changed in the editor. Also used while it stays open. The rest of the note is taken as it is stored now,
  // because a sync may have brought in changes from another device since the note was opened.
  const commitDraft = async (draft, options) => {
    const base = editBase.current
    const changes = changedFields(base, draft)
    if (!changes.length) return
    const stored = await db.get('notes', draft.id)
    if (!stored) {
      if (!isEmpty(draft)) await saveNote(draft, options)
      if (editBase.current === base) editBase.current = draft
      return
    }
    const next = { ...stored, ...Object.fromEntries(changes.map((k) => [k, draft[k]])) }
    if (changes.includes('body')) next.text = draft.text
    if (changes.includes('attachments')) {
      const [before, now] = [base, draft].map((n) => new Set(n.attachments.map((a) => a.id)))
      const removed = stored.attachments.filter((a) => before.has(a.id) && !now.has(a.id))
      const here = new Set(stored.attachments.map((a) => a.id))
      next.attachments = [...stored.attachments.filter((a) => !removed.includes(a)), ...draft.attachments.filter((a) => !before.has(a.id) && !here.has(a.id))]
      if (removed.length) await deleteUnusedFiles(removed, [draft.id])
    }
    // Both texts were changed: the other device's goes into the history.
    if (['title', 'body'].some((k) => changes.includes(k) && stored[k] !== base[k])) await db.keepVersion(stored)
    await saveNote(next, options)
    if (editBase.current === base) editBase.current = draft
  }

  const closeEditor = async (draft) => {
    const shrink = editorLeaving()
    setEditing(null)
    try {
      const saved = notes.find((n) => n.id === draft.id)
      if (saved && freshId.current === draft.id && isEmpty(draft)) return await deleteForever([saved]) // typed, then cleared
      await commitDraft(draft)
      flushSync()
    } finally { shrink(draft.id) }
  }

  // Something shared from another app becomes a new note. It is saved in the inbox at once, so nothing is lost if the
  // app is left before a folder is chosen; the folder and the page's title are added when they are known.
  const [sharing, setSharing] = useState(null) // the shared note that waits for a folder: { id, changes, title }
  const updateShared = async (share, changes) => {
    Object.assign(share.changes, changes)
    const saved = await db.get('notes', share.id) // not a copy from before: a sync can have run while the list was open
    return saved && saveNote({ ...saved, ...share.changes })
  }
  const openShared = async (share, folderId) => {
    setSharing(null)
    if (folderId) await updateShared(share, { folderId })
    if (share.title) {
      showSnack(t.readingTitle)
      await share.title
      setSnack(null)
    }
    const note = await db.get('notes', share.id)
    if (!note) return
    clearSearch()
    setView(note.folderId ? { type: 'folder', folderId: note.folderId } : { type: 'inbox' })
    openNote(note)
  }
  const addShared = async ({ title, text, files, failed }) => {
    if (openDraft.current) await commitDraft(openDraft.current())
    if (files.length) showSnack(t.addingShared)
    const attachments = await addFiles(files.map((f, i) => (f.name ? f : new File([f], t.sharedFile(i + 1), { type: f.type }))))
    if (failed) alert(t.shareFailed(failed))
    if (!title && !text && !attachments.length) return
    const body = (text ? textToHtml(text) : '') + attachments.map((a) => `<div data-attachment="${a.id}"></div>`).join('')
    const links = findLinks(text)
    const named = title && !findLinks(title).length // some apps send the address as the title
    const { id } = await saveNote(db.newNote({ title: named ? title : '', body, text, attachments }))
    const share = { id, changes: {} }
    if (!named && links.length === 1) {
      share.title = pageTitle(links[0].url).then((found) => (found || title) && updateShared(share, { title: found || title }))
    }
    setSnack(null)
    setDialog(null)
    setDrawerOpen(false)
    setEditing(null)
    if (folders.length) setSharing(share)
    else await openShared(share, null)
  }
  const addSharedRef = useRef(addShared)
  addSharedRef.current = addShared
  useEffect(() => { if (loaded) return listenForShares((share) => addSharedRef.current(share)) }, [loaded])

  // Archive / trash / restore from inside the editor: close it, then apply to the edited draft.
  const editorAction = async (kind, draft) => {
    const shrink = editorLeaving()
    setEditing(null)
    try {
      await commitDraft(draft)
      const note = await db.get('notes', draft.id)
      if (note) actions[kind](note)
    } finally { shrink(draft.id) }
  }

  // A folder's theme recolours the page while that folder is open.
  const openFolder = !searchOpen && view.type === 'folder' ? folderById[view.folderId] : null
  const th = openFolder && [openFolder, ...ancestors(openFolder, folderById).reverse()].map(folderTheme).find(Boolean)
  const themeStyle = th ? {
    '--accent': theme === 'dark' ? th.darkAccent : th.accent,
    '--bg': theme === 'dark' ? th.dark : th.light,
    '--accent-soft': `color-mix(in srgb, ${theme === 'dark' ? th.darkAccent : th.accent} 12%, ${theme === 'dark' ? th.dark : th.light})`,
  } : undefined

  const cardProps = {
    labelById, folderById, folders, t, lang, actions, dateField, onOpen: (note, card) => { growFrom(card); openNote(note) },
    selectedIds, selecting, onSelect: toggleSelected, previews: links.previews,
    inTrash: !searchOpen && view.type === 'trash', showFolder: searchOpen || view.type === 'label' || view.type === 'archive',
  }

  return (
    <div className={`app ${drawerOpen ? 'drawer-open' : ''} ${th ? 'themed' : ''}`} style={themeStyle}>
      <div className="topbar-wrap">
      <header className={`topbar ${searchOpen ? 'searching' : ''}`} inert={selecting}>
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
          <button className="icon-btn theme-btn" onClick={() => setTheme((x) => (x === 'dark' ? 'light' : 'dark'))}
            title={theme === 'dark' ? t.lightMode : t.darkMode} aria-label={theme === 'dark' ? t.lightMode : t.darkMode}>
            <Icon name={theme === 'dark' ? 'sun' : 'moon'} />
          </button>
          <button className="lang-btn" onClick={() => setLang((x) => (x === 'ar' ? 'en' : 'ar'))}>
            <Icon name="globe" size={18} /> {t.language}
          </button>
          <SyncButton sync={sync} t={t} lang={lang} onOpenSettings={() => setDialog('settings')} />
        </div>
      </header>
      {selecting && (
        <SelectionBar notes={selected} folders={folders} inTrash={cardProps.inTrash} t={t} run={runOnSelected} onClose={clearSelection} />
      )}
      </div>

      <div className="scrim" onClick={() => setDrawerOpen(false)} />
      <nav className="drawer" aria-label={t.menu}>
        <div className="drawer-scroll">
          <div className="nav-group">
            <NavItem icon="inbox" label={t.inbox} count={counts.inbox} active={view.type === 'inbox'} onClick={() => go({ type: 'inbox' })} />
          </div>

          <NavSection title={t.folders} open={!collapsed.has('sec:folders')} onToggle={() => toggleCollapsed('sec:folders')}>
            {flattenTree(folders, collapsed).map(({ folder: f, depth, hasChildren }) => (
              <NavItem key={f.id} icon={folderIcon(f)} color={folderTheme(f)?.[theme === 'dark' ? 'darkAccent' : 'accent']} label={f.name}
                count={counts[f.id]} depth={depth} expanded={hasChildren ? !collapsed.has(f.id) : undefined}
                active={view.type === 'folder' && view.folderId === f.id} onClick={() => tapFolder(f, hasChildren)}
                onHold={() => setDialog({ kind: 'folder', id: f.id })} />
            ))}
            <NavItem add icon="plus" label={t.newFolder} onClick={() => setDialog({ kind: 'folder' })} />
          </NavSection>

          <NavSection title={t.labels} open={!collapsed.has('sec:labels')} onToggle={() => toggleCollapsed('sec:labels')}>
            {labels.map((l) => (
              <NavItem key={l.id} icon="label" color={labelColor(l)} label={l.name}
                active={view.type === 'label' && view.labelId === l.id} onClick={() => go({ type: 'label', labelId: l.id })}
                onHold={() => setDialog({ kind: 'label', id: l.id })} />
            ))}
            <NavItem add icon="plus" label={t.createLabel} onClick={() => setDialog({ kind: 'label' })} />
          </NavSection>
        </div>

        <div className="drawer-bottom">
          <div className="nav-group">
            <NavItem icon="archive" label={t.archive} active={view.type === 'archive'} onClick={() => go({ type: 'archive' })} />
            <NavItem icon="trash" label={t.trash} active={view.type === 'trash'} onClick={() => go({ type: 'trash' })} />
            <NavItem icon="settings" label={t.settings} onClick={() => { if (narrow) setDrawerOpen(false); setDialog('settings') }} />
          </div>
          <div className="drawer-foot">{t.appName} {version.replace(/\.0$/, '')} · {sync.account ? t.notesSynced : t.notesLocal}</div>
        </div>
      </nav>

      <main className={`content layout-${layout} preview-${preview}`}>
        {!searchOpen && <h1 className="page-title" dir="auto">{heading}</h1>}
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
        {!searchOpen && visible.length > 0 && (
          <div className="view-bar">
            <span className="note-count">{t.noteCount(visible.length)}</span>
            {view.type !== 'trash' && visible.length > 1 && <>
              <ViewMenu icon="preview" label={t.previewSize} options={t.previews} value={preview} onChange={setPreview} />
              <ViewMenu icon="sort" label={t.sortBy} options={Object.fromEntries(SORTS.map((k) => [k, t.sorts[k]]))} value={sort} onChange={setSort} />
            </>}
          </div>
        )}
        {loaded && visible.length === 0 && (searching || !searchOpen) && (
          <div className="empty"><Icon name={emptyState[0]} size={96} /><p>{emptyState[1]}</p></div>
        )}

        {pinned.length > 0 && (
          <>
            <h2 className="section-title">{t.pinned}</h2>
            <NoteList notes={pinned} layout={layout} {...cardProps} />
            {others.length > 0 && !groups && <h2 className="section-title">{t.others}</h2>}
          </>
        )}
        {groups ? groups.map((g) => (
          <section key={g.key}>
            <h2 className="section-title">{g.title}</h2>
            <NoteList notes={g.notes} layout={layout} {...cardProps} />
          </section>
        )) : <NoteList notes={others} layout={layout} {...cardProps} />}
      </main>

      {view.type !== 'trash' && !selecting && (
        <button className="fab" onClick={newNote} aria-label={t.newNote} title={t.newNote}><Icon name="compose" size={24} /></button>
      )}

      {editing && (
        <NoteEditor key={editorKey} note={editing} labels={labels} folders={folders} t={t} lang={lang} onClose={closeEditor} onAutosave={(draft) => commitDraft(draft, { syncDelay: TYPING })}
          onCreateLabel={labelOps.create} onAction={editorAction} openDraft={openDraft} previews={links.previews} isNew={!notes.some((n) => n.id === editing.id)} />
      )}
      {sharing && <ShareFolderDialog key={sharing.id} folders={folders} t={t} onChoose={(id) => openShared(sharing, id)} />}
      {dialog === 'settings' && (
        <SettingsDialog t={t} theme={theme} setTheme={setTheme} lang={lang} setLang={setLang}
          fonts={fonts} setFonts={setFonts} preview={preview} setPreview={setPreview} sync={sync}
          onRestored={async () => { await reloadFromDb({ notes: true, labels: true, folders: true }); requestSync() }} onClose={() => setDialog(null)} />
      )}
      {dialog?.kind && (!dialog.id || dialogItem) && (
        <ItemDialog kind={dialog.kind} item={dialogItem} items={dialog.kind === 'folder' ? folders : labels} t={t} onClose={() => setDialog(null)}
          onCreate={dialog.kind === 'folder' ? createFolder : labelOps.create}
          onUpdate={(dialog.kind === 'folder' ? folderOps : labelOps).update} onDelete={dialog.kind === 'folder' ? deleteFolder : deleteLabel} />
      )}
      {snack && !editing && (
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

function NavSection({ title, open, onToggle, children }) {
  return (
    <section className="nav-section">
      <button className="nav-section-head" onClick={onToggle} aria-expanded={open}>
        <span className="nav-section-title">{title}</span>
        <Chevron open={open} />
      </button>
      {open && <div className="nav-group">{children}</div>}
    </section>
  )
}

const Chevron = ({ open }) => <span className={`nav-chevron ${open ? 'open' : ''}`}><Icon name={open ? 'chevronDown' : 'chevron'} size={20} /></span>

// `expanded` is set only for folders with subfolders. `onHold` runs on long press or right click.
function NavItem({ icon, label, active, onClick, onHold, count, color, depth = 0, expanded, add }) {
  const press = useLongPress(onClick, onHold)
  return (
    <div className={`nav-item ${active ? 'active' : ''} ${add ? 'add' : ''} ${depth ? 'nested' : ''}`} style={{ '--depth': depth }}>
      <button className="nav-main" {...press} aria-current={active ? 'page' : undefined} aria-expanded={expanded}
        aria-haspopup={onHold ? 'dialog' : undefined}>
        <span className="nav-icon" style={color ? { color } : undefined}><Icon name={icon} size={22} /></span>
        <span className="nav-label" dir="auto">{label}</span>
        {count > 0 && <span className="nav-count">{count}</span>}
        {expanded !== undefined && <Chevron open={expanded} />}
      </button>
    </div>
  )
}

function NoteList({ notes, layout, selectedIds, ...props }) {
  if (!notes.length) return null
  return (
    <div className={layout === 'grid' ? 'notes-grid' : 'notes-list'}>
      {notes.map((n) => <NoteCard key={n.id} note={n} row={layout === 'list'} selected={props.selecting && selectedIds.has(n.id)} {...props} />)}
    </div>
  )
}
