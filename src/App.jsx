import { useCallback, useEffect, useMemo, useRef, useState } from 'react'
import * as db from './db.js'
import { addFiles, deleteFiles, freeKeptDownloads } from './attachments.js'
import { dictionaries } from './i18n.js'
import Icon from './components/Icon.jsx'
import NoteCard from './components/NoteCard.jsx'
import NoteEditor from './components/NoteEditor.jsx'
import ItemDialog from './components/ItemDialog.jsx'
import SearchPanel from './components/SearchPanel.jsx'
import { labelColor, folderTheme, applyFonts, loadFonts, loadTextSize, applyTextSize, loadLook, applyLook, themeColors, PREVIEWS, sorters } from './meta.js'
import { Cover, folderCover } from './covers.jsx'
import Sheet from './components/Sheet.jsx'
import { useWide } from './media.js'
import ViewMenu from './components/ViewMenu.jsx'
import ReorderDialog from './components/ReorderDialog.jsx'
import PaneResizer from './components/PaneResizer.jsx'
import ShareSheet from './components/ShareSheet.jsx'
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
import { editorLeaving } from './slide.js'
import { version } from '../package.json'
import ErrorBoundary from './components/ErrorBoundary.jsx'
import DialogHost from './components/DialogHost.jsx'
import { alertDialog, confirmDialog } from './dialogs.js'

const byName = (a, b) => a.name.localeCompare(b.name)
const stored = (key, fallback) => localStorage.getItem(`notati.${key}`) ?? fallback
const safeParse = (raw, fallback) => {
  try { return JSON.parse(raw) ?? fallback } catch { return fallback }
}
const HOME = { type: 'inbox' }
const hasOpenTask = (n) => n.body.includes('data-checked="false"')
// Sections open and close inside the text, which is not an edit of the note.
const unfolded = (html) => html.replace(/(<details[^>]*?) open=""/g, '$1')
const attIds = (notes) => notes.flatMap((n) => n.attachments.map((a) => a.id))

// What the editor can change in a note.
const changedFields = (a, b) => ['title', 'body', 'color', 'pinned', 'archived', 'quick', 'folderId'].filter((k) => a[k] !== b[k])
  .concat(a.labels.join() === b.labels.join() ? [] : 'labels', attIds([a]).join() === attIds([b]).join() ? [] : 'attachments',
    a.hiddenLinks?.join() === b.hiddenLinks?.join() ? [] : 'hiddenLinks')

export default function App() {
  const [notes, setNotes] = useState([])
  const [labels, setLabels] = useState([])
  const [folders, setFolders] = useState([])
  const [loaded, setLoaded] = useState(false)
  const [view, setView] = useState(HOME)
  const [query, setQuery] = useState('')
  const [filters, setFilters] = useState({}) // { labelId, folderId ('inbox' or id), attType }
  const [searchFocus, setSearchFocus] = useState(false)
  const [sort, setSort] = useState(() => stored('sort', 'updated'))
  const [preview, setPreview] = useState(() => (PREVIEWS.includes(stored('preview')) ? stored('preview') : 'medium')) // how much of each note the list shows
  const [layouts, setLayouts] = useState(() => safeParse(stored('layouts', '{}'), {})) // 'grid' or 'list' for each folder, label or page that was switched
  const [collapsed, setCollapsed] = useState(() => new Set(safeParse(stored('collapsed', '[]'), []))) // folder ids and 'sec:folders' / 'sec:labels'
  const toggleCollapsed = (key) => setCollapsed((prev) => {
    const next = new Set(prev)
    if (next.has(key)) next.delete(key); else next.add(key)
    localStorage.setItem('notati.collapsed', JSON.stringify([...next]))
    return next
  })
  const [fonts, setFonts] = useState(loadFonts)
  const [textSize, setTextSize] = useState(loadTextSize)
  const [theme, setTheme] = useState(() =>
    stored('theme', matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light'))
  const [look, setLook] = useState(loadLook)
  const [lang, setLang] = useState(() => stored('lang', 'ar'))
  const [drawerOpen, setDrawerOpen] = useState(false) // on a narrow screen; a wide one always shows the menu
  const [editing, setEditing] = useState(null) // note object being edited
  const [dialog, setDialog] = useState(null) // 'settings', 'more', 'reorder', or { kind: 'folder' | 'label', id } where no id means a new one
  const [focus, setFocus] = useState(false) // on a wide screen: only the open note
  const wide = useWide()
  const [selectedIds, setSelectedIds] = useState(() => new Set()) // notes picked with a long press
  const [snack, setSnack] = useState(null)
  const snackTimer = useRef()
  const t = dictionaries[lang]

  const openDraft = useRef(null) // gives the open editor's draft
  const editBase = useRef(null) // the note as the open editor got it or last saved it
  const [editorKey, setEditorKey] = useState(0)
  const openedWith = useRef([]) // the words searched for when the open note was chosen
  const openNote = useCallback((note, words = []) => {
    openedWith.current = words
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

  // Load from IndexedDB.
  useEffect(() => {
    (async () => {
      navigator.storage?.persist?.() // ask the browser not to evict attachments
      const [n, l, f] = await Promise.all([db.getAll('notes'), db.getAll('labels'), db.getAll('folders')])
      setNotes(n)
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
    localStorage.setItem('notati.sort', sort)
    localStorage.setItem('notati.layouts', JSON.stringify(layouts))
    localStorage.setItem('notati.preview', preview)
    setBarsTheme(theme)
  }, [lang, theme, sort, layouts, preview, t.appName])

  useEffect(() => {
    applyLook(look, theme === 'dark')
    document.querySelector('meta[name="theme-color"]').content = getComputedStyle(document.documentElement).getPropertyValue('--bg').trim() // the browser's bar
    localStorage.setItem('notati.look', JSON.stringify(look))
  }, [look, theme])

  useEffect(() => {
    applyFonts(fonts.ar, fonts.en)
    localStorage.setItem('notati.fonts', JSON.stringify(fonts))
  }, [fonts])

  useEffect(() => {
    applyTextSize(textSize, lang)
    localStorage.setItem('notati.textSize', JSON.stringify(textSize))
  }, [textSize, lang])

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

  const saveNotes = useCallback(async (list, { touch = true, syncDelay } = {}) => {
    if (!list.length) return []
    const now = new Date().toISOString()
    const deviceId = db.getDeviceId()
    const nextList = list.map((note) => ({ ...(touch ? { ...note, updatedAt: now, deviceId } : note), _dirty: true }))
    const byId = new Map(nextList.map((n) => [n.id, n]))
    setNotes((prev) => {
      const updated = prev.map((x) => {
        if (!byId.has(x.id)) return x
        const n = byId.get(x.id)
        byId.delete(x.id)
        return n
      })
      return byId.size ? [...updated, ...byId.values()] : updated
    })
    for (const next of nextList) await db.putNote(next)
    requestSync(syncDelay)
    return nextList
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
    setEditing((open) => (open && ids.includes(open.id) ? null : open))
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

  // What the editor does to a whole note. Each one offers undo.
  const actions = useMemo(() => ({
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
    deleteForever: async (n) => {
      if (await confirmDialog(t.deleteForeverConfirm, { danger: true, okLabel: t.deleteForever })) deleteForever([n])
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
  const reorderFolders = async (ids) => {
    const moved = ids.filter((id) => folderById[id]).map((id, order) => ({ ...folderById[id], order })).filter((f) => f.order !== folderById[f.id].order)
      .map((f) => ({ ...f, updatedAt: new Date().toISOString() }))
    if (!moved.length) return
    setFolders((prev) => prev.map((f) => moved.find((m) => m.id === f.id) || f))
    for (const f of moved) await db.put('folders', f)
    await recordCollectionChange('folders')
    requestSync()
  }
  const folderOps = namedStore('folders', folders, setFolders, { parentId: null })

  const deleteLabel = async (id) => {
    if (view.type === 'label' && view.labelId === id) setView(HOME)
    setLabels((prev) => prev.filter((l) => l.id !== id))
    await db.remove('labels', id)
    await recordCollectionChange('labels', id)
    await saveNotes(notes.filter((x) => x.labels.includes(id)).map((n) => ({ ...n, labels: n.labels.filter((x) => x !== id) })), { touch: false })
  }
  // Deleting a folder moves its subfolders and notes up one level (top-level folders send notes to the Inbox).
  const deleteFolder = async (id) => {
    const parentId = folders.find((f) => f.id === id)?.parentId ?? null
    if (view.type === 'folder' && view.folderId === id) setView(parentId ? { type: 'folder', folderId: parentId } : HOME)
    const children = folders.filter((f) => f.parentId === id).map((f) => ({ ...f, parentId, updatedAt: new Date().toISOString() }))
    setFolders((prev) => prev.filter((f) => f.id !== id).map((f) => children.find((c) => c.id === f.id) || f))
    await db.remove('folders', id)
    for (const c of children) await db.put('folders', c)
    await recordCollectionChange('folders', id)
    await saveNotes(notes.filter((x) => x.folderId === id).map((n) => ({ ...n, folderId: parentId })), { touch: false })
  }

  const labelName = useMemo(() => Object.fromEntries(labels.map((l) => [l.id, l.name])), [labels])
  const labelById = useMemo(() => Object.fromEntries(labels.map((l) => [l.id, l])), [labels])
  const folderById = useMemo(() => Object.fromEntries(folders.map((f) => [f.id, f])), [folders])
  const folderName = useMemo(() => Object.fromEntries(folders.map((f) => [f.id, f.name])), [folders])

  // The open folder or label can be deleted on another device.
  const viewGone = loaded && ((view.type === 'folder' && !folderById[view.folderId]) || (view.type === 'label' && !labelById[view.labelId]))
  useEffect(() => { if (viewGone) setView(HOME) }, [viewGone])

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
        (!q || matches(searchFields(n, names(n)), words)))
    } else if (searchOpen) list = []
    else if (view.type === 'archive') list = notes.filter((n) => n.archived && live(n))
    else if (view.type === 'trash') list = notes.filter((n) => n.trashed)
    else if (view.type === 'label') list = notes.filter((n) => live(n) && n.labels.includes(view.labelId))
    else if (view.type === 'folder') list = notes.filter((n) => live(n) && !n.archived && n.folderId === view.folderId)
    else if (view.type === 'shelf') list = []
    else {
      const shown = { all: () => true, inbox: (n) => !folderName[n.folderId], quick: (n) => n.quick, todo: hasOpenTask }[view.type]
      list = notes.filter((n) => live(n) && !n.archived && shown(n))
    }
    const order = sorters[sort] || sorters.updated
    const pinnedFirst = !searching && view.type !== 'archive' && view.type !== 'trash'
    return list.sort((a, b) => (pinnedFirst && !!b.pinned - !!a.pinned) || order(a, b))
  }, [notes, view, q, filters, searching, searchOpen, labelName, folderName, t.inbox, sort])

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
      if (!(await confirmDialog(before.length === 1 ? t.deleteForeverConfirm : t.deleteSelectedConfirm, { danger: true, okLabel: t.deleteForever }))) return
      clearSelection()
      return deleteForever(before)
    }
    clearSelection()
    const change = bulk[kind](value)
    const done = t.bulkDone[kind === 'archive' && !value ? 'unarchive' : kind]
    if (done) showSnack(`${done}: ${t.noteCount(before.length)}`, () => saveNotes(before, { touch: false }))
    await saveNotes(before.map((n) => ({ ...n, ...change(n) })))
  }

  const clearSearch = () => { setQuery(''); setFilters({}); setSearchFocus(false) }

  // Escape closes search from anywhere in the panel (the editor handles its own Escape).
  useEffect(() => {
    if ((!searchOpen && !selecting) || (editing && !wide) || dialog) return
    const onKey = (e) => { if (e.key !== 'Escape') return
      if (selecting) return clearSelection()
      clearSearch()
      document.activeElement?.blur() }
    addEventListener('keydown', onKey)
    return () => removeEventListener('keydown', onKey)
  }, [searchOpen, selecting, editing, dialog, wide])

  // Android's back button undoes one step at a time: dialog or menu, search, drawer, then back to all notes.
  useBack(view.type !== HOME.type, () => setView(HOME))
  useBack(drawerOpen && !wide, () => setDrawerOpen(false), view.type) // stays on top when a tap in the menu changes the view
  useBack(searchOpen, clearSearch)
  useBack(selecting, clearSelection)
  useBack(dialog === 'settings', () => setDialog(null)) // the others are sheets, which do this themselves

  const counts = useMemo(() => {
    const c = { all: 0, inbox: 0, quick: 0, todo: 0 }
    for (const n of notes) {
      if (n.trashed || n.archived) continue
      c.all++
      if (n.quick) c.quick++
      if (hasOpenTask(n)) c.todo++
      if (folderName[n.folderId]) c[n.folderId] = (c[n.folderId] || 0) + 1
      else c.inbox++
    }
    return c
  }, [notes, folderName])

  const emptyState = searchOpen ? ['search', t.emptySearch]
    : { archive: ['archive', t.emptyArchive], trash: ['trash', t.emptyTrashView], label: ['label', t.emptyLabel],
        folder: ['folder', t.emptyFolder], inbox: ['inbox', t.emptyInbox], all: ['note', t.emptyAll], quick: ['zap', t.emptyQuick], todo: ['taskList', t.emptyTodo] }[view.type]

  const heading = { archive: t.archive, trash: t.trash, label: labelName[view.labelId],
    folder: folderName[view.folderId], inbox: t.inbox, all: t.allNotes, quick: t.quick, todo: t.todo, shelf: t.shelf }[view.type]

  const go = (v) => {
    setView(v)
    clearSearch()
    setDrawerOpen(false)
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

  // A second tap while a note is on its way opens nothing.
  const opening = useRef(false)
  const once = (open) => async (...args) => {
    if (opening.current) return
    opening.current = true
    try { await open(...args) } finally { opening.current = false }
  }
  const freshId = useRef() // the note the + button made, dropped if it is left empty
  const newNote = once(async () => {
    await leaveNote()
    const note = db.newNote({
      labels: view.type === 'label' ? [view.labelId] : [],
      folderId: view.type === 'folder' ? view.folderId : null,
      ...(view.type === 'quick' ? { quick: true } : {}),
    })
    freshId.current = note.id
    openNote(note)
  })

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
    const onlyFolding = changes.length === 1 && changes[0] === 'body' && unfolded(base.body) === unfolded(draft.body)
    await saveNote(next, onlyFolding ? { ...options, touch: false } : options)
    if (editBase.current === base) editBase.current = draft
  }

  // Saves the note being left. One that was new and is empty again is dropped.
  const settle = async (draft) => {
    const saved = notes.find((n) => n.id === draft.id)
    if (saved && freshId.current === draft.id && isEmpty(draft)) return deleteForever([saved]) // typed, then cleared
    await commitDraft(draft)
    flushSync()
  }
  // On a wide screen the list stays in reach while a note is open, so another one can be opened from it.
  const leaveNote = async () => { if (openDraft.current) await settle(openDraft.current()) }

  const closeEditor = async (draft) => {
    if (!wide) editorLeaving()
    setEditing(null)
    await settle(draft)
  }

  const openFromList = once(async (note) => {
    if (editing?.id === note.id) return
    await leaveNote()
    openNote((await db.get('notes', note.id)) || note, found)
  })

  // The list can change the note that is open beside it: show that, unless the note was edited since.
  useEffect(() => {
    const draft = wide && editing && openDraft.current?.()
    const latest = draft && notes.find((n) => n.id === draft.id)
    if (!latest || changedFields(editBase.current, draft).length) return
    if (latest.trashed !== draft.trashed) setEditing(null)
    else if (changedFields(editBase.current, latest).length) openNote(latest)
  }, [notes, wide, editing, openNote])

  useEffect(() => { if (!editing || !wide) setFocus(false) }, [editing, wide])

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
    setView(note.folderId ? { type: 'folder', folderId: note.folderId } : HOME)
    openNote(note)
  }
  const addShared = async ({ title, text, files, failed }) => {
    if (openDraft.current) await commitDraft(openDraft.current())
    if (files.length) showSnack(t.addingShared)
    const attachments = await addFiles(files.map((f, i) => (f.name ? f : new File([f], t.sharedFile(i + 1), { type: f.type }))))
    if (failed) alertDialog(t.shareFailed(failed))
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

  const searchField = useRef()
  // Keyboard shortcuts: Alt+N for a new note and Ctrl+K for the search. Browsers keep Ctrl+N for themselves. They go by the
  // key's place, so they work with an Arabic keyboard too, and wait while a menu or a note covers the list.
  const shortcut = useRef()
  shortcut.current = (e) => {
    const isNew = e.code === 'KeyN' && e.altKey && !e.ctrlKey && !e.metaKey && !e.shiftKey
    const isSearch = e.code === 'KeyK' && (e.ctrlKey || e.metaKey) && !e.altKey && !e.shiftKey
    if (!isNew && !isSearch) return
    e.preventDefault()
    if (e.repeat || document.querySelector('.modal-backdrop, .lightbox')) return
    if (isNew) { if (view.type !== 'trash') newNote(); return }
    setFocus(false)
    setDrawerOpen(false)
    setSearchFocus(true)
    setTimeout(() => searchField.current?.select()) // once focus mode has shown the list again
  }
  useEffect(() => {
    const onKey = (e) => shortcut.current(e)
    addEventListener('keydown', onKey)
    return () => removeEventListener('keydown', onKey)
  }, [])

  // Archive / trash / restore from inside the editor: close it, then apply to the edited draft.
  const editorAction = async (kind, draft) => {
    if (!wide) editorLeaving()
    setEditing(null)
    await commitDraft(draft)
    const note = await db.get('notes', draft.id)
    if (note) actions[kind](note)
  }

  // A folder's theme recolours the page while that folder is open.
  const openFolder = !searchOpen && view.type === 'folder' ? folderById[view.folderId] : null
  const th = openFolder && [openFolder, ...ancestors(openFolder, folderById).reverse()].map(folderTheme).find(Boolean)
  const themeStyle = themeColors(th, theme === 'dark')
  const openLabel = !searchOpen && view.type === 'label' ? labelById[view.labelId] : null

  const found = useMemo(() => searchWords(q), [q]) // marked in the list and in the note opened from it
  const cardProps = {
    labelById, folderById, t, lang, onOpen: openFromList, selecting, onSelect: toggleSelected, previews: links.previews,
    showFolder: searchOpen || view.type !== 'folder', words: found, preview,
    onSwipe: !searchOpen && view.type === 'trash' ? undefined : actions.archive, leaves: !searchOpen && view.type !== 'label',
  }
  const canAdd = view.type !== 'trash'
  const addButton = (
    <button className="add-btn" onClick={newNote} disabled={!canAdd} aria-label={t.newNote} title={`${t.newNote} (Alt+N)`}><Icon name="plus" /></button>
  )
  const viewMenu = <ViewMenu sort={sort} setSort={setSort} t={t} />
  const onShelf = !searchOpen && view.type === 'shelf'
  const layoutKey = searchOpen ? 'search' : view.folderId || view.labelId || view.type
  const grid = (layouts[layoutKey] ?? stored('layout')) === 'grid' // 'layout' was the one choice for all in 0.3.0
  const layoutLabel = grid ? t.listView : t.gridView
  const layoutButton = (
    <button className="icon-btn" onClick={() => setLayouts({ ...layouts, [layoutKey]: grid ? 'list' : 'grid' })} disabled={onShelf} title={layoutLabel} aria-label={layoutLabel}><Icon name={grid ? 'listView' : 'gridView'} /></button>
  )
  const noteCount = view.type !== 'shelf' && (
    <span className="page-count">{t.noteCount(visible.length)}{!wide && canAdd && visible.length > 1 && ` · ${t.sortBy}: ${t.sorts[sort]}`}</span>
  )
  const itemMenu = openFolder ? { label: t.editFolder, item: { kind: 'folder', id: openFolder.id } }
    : openLabel ? { label: t.editLabel, item: { kind: 'label', id: openLabel.id } } : null

  return (
    <div className={`app ${drawerOpen ? 'drawer-open' : ''} ${th ? 'themed' : ''} ${focus ? 'focus' : ''}`} style={themeStyle}>
      <div className="scrim" onClick={() => setDrawerOpen(false)} />
      <nav className="drawer" aria-label={t.menu}>
        <div className="drawer-scroll">
          <NavItem icon="inbox" label={t.inbox} count={counts.inbox} active={view.type === 'inbox'} onClick={() => go(HOME)} />
          <NavItem icon="note" label={t.allNotes} count={counts.all} active={view.type === 'all'} onClick={() => go({ type: 'all' })} />
          <NavItem icon="zap" label={t.quick} count={counts.quick} active={view.type === 'quick'} onClick={() => go({ type: 'quick' })} />
          <NavItem icon="taskList" label={t.todo} count={counts.todo} active={view.type === 'todo'} onClick={() => go({ type: 'todo' })} />
          <NavItem icon="shelf" label={t.shelf} active={view.type === 'shelf'} onClick={() => go({ type: 'shelf' })} />

          <NavSection title={t.folders} open={!collapsed.has('sec:folders')} onToggle={() => toggleCollapsed('sec:folders')}
            addLabel={t.newFolder} onAdd={() => setDialog({ kind: 'folder' })}
            arrangeLabel={t.reorderFolders} onArrange={folders.length > 1 ? () => setDialog('reorder') : undefined}>
            {flattenTree(folders, collapsed).map(({ folder: f, depth, hasChildren }) => (
              <NavItem key={f.id} cover={folderCover(f)} label={f.name}
                count={counts[f.id]} depth={depth} expanded={hasChildren ? !collapsed.has(f.id) : undefined}
                active={view.type === 'folder' && view.folderId === f.id} onClick={() => tapFolder(f, hasChildren)}
                onHold={() => setDialog({ kind: 'folder', id: f.id })} />
            ))}
          </NavSection>

          <NavSection title={t.labels} open={!collapsed.has('sec:labels')} onToggle={() => toggleCollapsed('sec:labels')}
            addLabel={t.createLabel} onAdd={() => setDialog({ kind: 'label' })}>
            {labels.map((l) => (
              <NavItem key={l.id} icon="label" color={labelColor(l)} label={l.name}
                active={view.type === 'label' && view.labelId === l.id} onClick={() => go({ type: 'label', labelId: l.id })}
                onHold={() => setDialog({ kind: 'label', id: l.id })} />
            ))}
          </NavSection>
        </div>

        <div className="drawer-bottom">
          <NavItem icon="archive" label={t.archive} active={view.type === 'archive'} onClick={() => go({ type: 'archive' })} />
          <NavItem icon="trash" label={t.trash} active={view.type === 'trash'} onClick={() => go({ type: 'trash' })} />
          <NavItem icon="settings" label={t.settings} onClick={() => { setDrawerOpen(false); setDialog('settings') }} />
          <div className="drawer-foot">{t.appName} <bdi>{version}</bdi> · {sync.account ? t.notesSynced : t.notesLocal}</div>
        </div>
      </nav>

      <div className="list-pane">
        <div className="list-top">
          {(wide || searchOpen) && (
            <header className="search-row" inert={selecting}>
              <label className="search">
                <Icon name="search" />
                <input ref={searchField} title={wide ? `${t.search} (Ctrl+K)` : undefined} value={query} onChange={(e) => setQuery(e.target.value)} placeholder={t.searchPlaceholder} dir="auto"
                  autoFocus={!wide} onFocus={() => setSearchFocus(true)} />
                {searchOpen && (
                  <button className="icon-btn small" onClick={clearSearch} aria-label={t.close}><Icon name="close" size={18} /></button>
                )}
              </label>
              {wide && addButton}
            </header>
          )}
          {selecting && (
            <SelectionBar notes={selected} folders={folders} inTrash={!searchOpen && view.type === 'trash'} t={t} run={runOnSelected} onClose={clearSelection} />
          )}
        </div>

        <main className={`content preview-${preview}`}>
          {!searchOpen && (
            <div className="page-head">
              {openFolder && <Cover name={folderCover(openFolder)} width={44} />}
              <div className="page-name">
                <h1 className="page-title" dir="auto">{heading}</h1>
                {!wide && noteCount}
              </div>
              <div className="page-tools">
                {wide && noteCount}
                {wide && itemMenu && (
                  <button className="icon-btn" onClick={() => setDialog(itemMenu.item)} title={itemMenu.label} aria-label={itemMenu.label}><Icon name="more" /></button>
                )}
                {wide && canAdd && view.type !== 'shelf' && viewMenu}
                {wide && view.type !== 'shelf' && layoutButton}
                {view.type === 'shelf' && folders.length > 1 && (
                  <button className="icon-btn" onClick={() => setDialog('reorder')} title={t.reorderFolders} aria-label={t.reorderFolders}><Icon name="drag" /></button>
                )}
                <SyncButton sync={sync} t={t} lang={lang} onOpenSettings={() => setDialog('settings')} />
              </div>
            </div>
          )}
          {searchOpen && (
            <SearchPanel t={t} filters={filters} setFilters={setFilters}
              labels={labels} folders={folders} count={searching ? visible.length : null} />
          )}
          {view.type === 'trash' && !searchOpen && (
            <div className="trash-bar">
              <span>{t.trashNotice}</span>
              {visible.length > 0 && (
                <button className="text-btn" onClick={async () => { if (await confirmDialog(t.emptyTrashConfirm, { danger: true, okLabel: t.emptyTrash })) deleteForever(visible) }}>
                  {t.emptyTrash}
                </button>
              )}
            </div>
          )}
          {view.type === 'shelf' && !searchOpen && (
            <div className="shelf">
              {flattenTree(folders).map(({ folder: f }) => (
                <ShelfBook key={f.id} folder={f} count={t.noteCount(counts[f.id] || 0)} onOpen={() => go({ type: 'folder', folderId: f.id })}
                  onHold={() => setDialog({ kind: 'folder', id: f.id })} />
              ))}
              <button className="book" onClick={() => setDialog({ kind: 'folder' })}>
                <span className="cover new" style={{ '--w': '110px' }}><Icon name="plus" /></span>
                <span className="book-name">{t.newFolder}</span>
              </button>
            </div>
          )}
          {openFolder && (childrenMap(folders).get(openFolder.id) || []).length > 0 && (
            <div className="subfolders">
              {childrenMap(folders).get(openFolder.id).map((f) => (
                <button key={f.id} className="filter-chip" onClick={() => go({ type: 'folder', folderId: f.id })}>
                  <Cover name={folderCover(f)} width={16} /> <bdi>{f.name}</bdi>
                  {counts[f.id] > 0 && <span className="count">{counts[f.id]}</span>}
                </button>
              ))}
            </div>
          )}
          {loaded && visible.length === 0 && emptyState && (searching || !searchOpen) && (
            <div className="empty"><Icon name={emptyState[0]} size={48} /><p>{emptyState[1]}</p></div>
          )}
          {visible.length > 0 && (
            <div className={`note-list ${grid ? 'grid' : ''}`}>
              {visible.map((n) => <NoteCard key={n.id} note={n} selected={selecting && selectedIds.has(n.id)} current={wide && editing?.id === n.id} {...cardProps} />)}
            </div>
          )}
        </main>
      </div>

      {wide && <PaneResizer label={t.listWidth} />}

      {!wide && (
        <div className="bottom-bar" role="toolbar" inert={selecting}>
          <button className="icon-btn" onClick={() => setDrawerOpen(true)} title={t.menu} aria-label={t.menu}><Icon name="menu" /></button>
          <button className="icon-btn" onClick={() => setSearchFocus(true)} title={t.search} aria-label={t.search}><Icon name="search" /></button>
          {viewMenu}
          {layoutButton}
          <button className="icon-btn" onClick={() => setDialog('more')} title={t.moreOptions} aria-label={t.moreOptions} aria-haspopup="dialog"><Icon name="more" /></button>
          {addButton}
        </div>
      )}

      {editing ? (
        <ErrorBoundary key={`eb-${editorKey}`}>
          <NoteEditor key={editorKey} note={editing} labels={labels} folders={folders} t={t} lang={lang} onClose={closeEditor} onAutosave={(draft) => commitDraft(draft, { syncDelay: TYPING })}
            onCreateLabel={labelOps.create} onAction={editorAction} openDraft={openDraft} previews={links.previews} isNew={!notes.some((n) => n.id === editing.id)}
            pane={wide} focus={focus} setFocus={setFocus} words={openedWith.current} />
        </ErrorBoundary>
      ) : wide && (
        <div className="editor-pane nothing"><Icon name="note" size={48} /><p>{t.chooseNote}</p></div>
      )}
      {dialog === 'more' && (
        <Sheet label={t.moreOptions} onClose={() => setDialog(null)} rows={[
          ...(itemMenu ? [{ icon: 'edit', label: itemMenu.label, onClick: () => setDialog(itemMenu.item) }] : []),
          { icon: 'shelf', label: t.shelf, onClick: () => go({ type: 'shelf' }) },
          { icon: theme === 'dark' ? 'sun' : 'moon', label: theme === 'dark' ? t.lightMode : t.darkMode, onClick: () => setTheme(theme === 'dark' ? 'light' : 'dark') },
          { icon: 'settings', label: t.settings, onClick: () => setDialog('settings') },
        ]} />
      )}
      {dialog === 'reorder' && <ReorderDialog folders={folders} onReorder={reorderFolders} onClose={() => setDialog(null)} t={t} />}
      {sharing && (
        <ShareSheet key={sharing.id} note={notes.find((n) => n.id === sharing.id)} previews={links.previews} folders={folders} t={t}
          onCreateFolder={(name, extra) => createFolder(name, { parentId: null, ...extra })} onSave={(id) => openShared(sharing, id)} />
      )}
      {dialog === 'settings' && (
        <SettingsDialog t={t} theme={theme} setTheme={setTheme} look={look} setLook={setLook} lang={lang} setLang={setLang}
          fonts={fonts} setFonts={setFonts} textSize={textSize} setTextSize={setTextSize} preview={preview} setPreview={setPreview} sync={sync}
          onRestored={async () => { await reloadFromDb({ notes: true, labels: true, folders: true }); requestSync() }} onClose={() => setDialog(null)} />
      )}
      {dialog?.kind && (!dialog.id || dialogItem) && (
        <ItemDialog kind={dialog.kind} item={dialogItem} items={dialog.kind === 'folder' ? folders : labels} t={t} onClose={() => setDialog(null)}
          onCreate={dialog.kind === 'folder' ? createFolder : labelOps.create}
          onUpdate={(dialog.kind === 'folder' ? folderOps : labelOps).update} onDelete={dialog.kind === 'folder' ? deleteFolder : deleteLabel} />
      )}
      {snack && (wide || !editing) && (
        <div className="snackbar" role="status">
          <span>{snack.msg}</span>
          {snack.undo && (
            <button className="text-btn" onClick={() => { snack.undo(); setSnack(null) }}>{t.undo}</button>
          )}
        </div>
      )}
      <DialogHost t={t} />
    </div>
  )
}

function NavSection({ title, open, onToggle, addLabel, onAdd, arrangeLabel, onArrange, children }) {
  return (
    <section className="nav-section">
      <div className="nav-section-head">
        <button className="nav-section-title" onClick={onToggle} aria-expanded={open}>{title} <Chevron open={open} /></button>
        {onArrange && <button className="icon-btn small" onClick={onArrange} title={arrangeLabel} aria-label={arrangeLabel}><Icon name="drag" /></button>}
        <button className="icon-btn small" onClick={onAdd} title={addLabel} aria-label={addLabel}><Icon name="plus" /></button>
      </div>
      {open && <div className="nav-section-body">{children}</div>}
    </section>
  )
}

const Chevron = ({ open }) => <span className={`nav-chevron ${open ? 'open' : ''}`}><Icon name={open ? 'chevronDown' : 'chevron'} size={18} /></span>

// `expanded` is set only for notebooks with others inside. `onHold` runs on long press or right click.
function NavItem({ icon, cover, label, active, onClick, onHold, count, color, depth = 0, expanded }) {
  const press = useLongPress(onClick, onHold)
  return (
    <div className={`nav-item ${active ? 'active' : ''} ${depth ? 'nested' : ''}`} style={{ '--depth': depth }}>
      <button className="nav-main" {...press} aria-current={active ? 'page' : undefined} aria-expanded={expanded}
        aria-haspopup={onHold ? 'dialog' : undefined}>
        <span className="nav-icon" style={color ? { color } : undefined}>{cover ? <Cover name={cover} width={24} /> : <Icon name={icon} />}</span>
        <span className="nav-label" dir="auto">{label}</span>
        {expanded !== undefined && <Chevron open={expanded} />}
        {count > 0 && <span className="nav-count">{count}</span>}
      </button>
    </div>
  )
}

function ShelfBook({ folder, count, onOpen, onHold }) {
  const press = useLongPress(onOpen, onHold)
  return (
    <button className="book" {...press} aria-haspopup="dialog">
      <Cover name={folderCover(folder)} width={110} />
      <bdi className="book-name">{folder.name}</bdi>
      <span className="book-count">{count}</span>
    </button>
  )
}
