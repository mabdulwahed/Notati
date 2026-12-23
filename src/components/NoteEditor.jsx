import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import Icon from './Icon.jsx'
import ColorPicker from './ColorPicker.jsx'
import LabelPicker from './LabelPicker.jsx'
import FolderPicker from './FolderPicker.jsx'
import { useNoteEditor, EditorContent, QuickTools, Toolbar } from './RichEditor.jsx'
import { AttachmentPanel, AttachmentsProvider } from './Attachments.jsx'
import { canMove, insertAttachments, moveAttachment, placedInHtml, removeAttachment, withoutMissing } from './InlineAttachment.jsx'
import { addFiles } from '../attachments.js'
import LabelSuggest from './LabelSuggest.jsx'
import TitleField from './TitleField.jsx'
import Sheet from './Sheet.jsx'
import HistoryDialog from './HistoryDialog.jsx'
import { keepVersion } from '../db.js'
import LabelChip from './LabelChip.jsx'
import { useBack } from '../back.js'
import { editorShown } from '../slide.js'
import { directionOf } from '../direction.js'
import { setStartDirection } from './LineDirection.js'
import { shownLinks } from '../previews.js'
import { LinkCards } from './LinkCards.jsx'

// `pane` shows the note beside the list instead of over it, and `focus` hides everything else. `words` are those it was found by.
export default function NoteEditor({ note, labels, folders, t, lang, onClose, onAutosave, onCreateLabel, onAction, isNew, openDraft, previews, pane, focus, setFocus, words }) {
  const [draft, setDraft] = useState(note)
  const [popover, setPopover] = useState(null) // 'color' | 'labels' | 'folder' | 'add' | 'more' | 'history'
  const [showFormat, setShowFormat] = useState(false) // formatting takes the place of the other tools
  const [busy, setBusy] = useState(false)
  const [dragging, setDragging] = useState(false)
  const fileInput = useRef()
  const mediaInput = useRef()
  const cameraInput = useRef()
  const draftRef = useRef(draft)
  draftRef.current = draft
  useEffect(() => {
    openDraft.current = () => draftRef.current // the app saves it before opening another note in its place
    return () => { openDraft.current = null }
  }, [openDraft])
  const readOnly = note.trashed
  const [settled, setSettled] = useState(note) // the draft once typing stops, so half an address gets no card
  useEffect(() => {
    const timer = setTimeout(() => setSettled(draft), 800)
    return () => clearTimeout(timer)
  }, [draft])
  const links = shownLinks({ ...settled, hiddenLinks: draft.hiddenLinks })
  const set = (patch) => setDraft((d) => ({ ...d, ...patch }))
  const close = () => { if (!busy) onClose(draftRef.current) }

  const box = useRef()
  useLayoutEffect(() => { if (!pane) editorShown(box.current) }, [])
  // Starts at the first word that was searched for.
  useEffect(() => {
    const found = [...box.current.querySelectorAll('.rich-content .found')].find((el) => el.offsetParent)
    const scroller = box.current.querySelector('.editor-scroll')
    if (found) scroller.scrollTop += found.getBoundingClientRect().top - scroller.getBoundingClientRect().top - scroller.clientHeight / 3
  }, [])

  useBack(true, close)

  // The system can end a phone app at any moment once it is in the background, so save shortly after each change,
  // and again when the page is hidden.
  const autosaveRef = useRef(onAutosave)
  autosaveRef.current = onAutosave
  useEffect(() => {
    if (readOnly) return
    const onHide = () => { if (document.visibilityState === 'hidden') autosaveRef.current(draftRef.current) }
    document.addEventListener('visibilitychange', onHide)
    return () => document.removeEventListener('visibilitychange', onHide)
  }, [readOnly])
  useEffect(() => {
    if (readOnly || draft === note) return
    const timer = setTimeout(() => autosaveRef.current(draftRef.current), 1000)
    return () => clearTimeout(timer)
  }, [draft, note, readOnly])

  useEffect(() => {
    const onKey = (e) => {
      if (e.key !== 'Escape') return
      if (popover) setPopover(null)
      else if (pane) setFocus(false)
      else if (!busy) onClose(draftRef.current)
    }
    addEventListener('keydown', onKey)
    return () => removeEventListener('keydown', onKey)
  }, [popover, busy, onClose, pane, setFocus])

  const attach = async (files) => {
    if (!files.length || readOnly) return
    setBusy(true)
    try {
      const added = await addFiles(files)
      setDraft((d) => ({ ...d, attachments: [...d.attachments, ...added] }))
      insertAttachments(editor, added.map((a) => a.id), usedText.current)
    } finally {
      setBusy(false)
    }
  }
  const pick = (input) => { const files = [...input.files]; input.value = ''; attach(files) }

  const attachRef = useRef(attach)
  attachRef.current = attach
  const usedText = useRef(false) // until the text is touched there is no cursor to insert at
  // A # in the title or the text offers the labels. The chosen one is written there and added to the note.
  const [typed, setTyped] = useState(null)
  const labelNames = useRef(new Set())
  useEffect(() => { labelNames.current = new Set(labels.map((l) => l.name)) }, [labels])
  const addLabel = ({ id }) => setDraft((d) => (d.labels.includes(id) ? d : { ...d, labels: [...d.labels, id] }))
  const pickLabel = async (label) => {
    setTyped(null)
    const name = label?.name ?? typed.query
    labelNames.current.add(name) // coloured at once, before a new one is stored
    typed.apply(name)
    addLabel(label ?? await onCreateLabel(name))
  }
  // An empty note goes on in the language of its title, or of the interface.
  const startDirection = directionOf(draft.title) || (lang === 'ar' ? 'rtl' : 'ltr')
  const editor = useNoteEditor({
    startDirection,
    value: note.body, placeholder: t.body, readOnly, t, words,
    onChange: (body, text) => set({ body, text }),
    onFiles: (files) => attachRef.current(files),
    onFocus: () => { usedText.current = true },
    onLabelTyped: setTyped, labelNames: () => labelNames.current,
    hasAttachment: (id) => draftRef.current.attachments.some((a) => a.id === id),
  })

  useEffect(() => { if (editor) setStartDirection(editor, startDirection) }, [editor, startDirection])

  // Brings back an earlier text. The one it replaces goes into the history first.
  const restoreVersion = async (version) => {
    await keepVersion({ ...draftRef.current, updatedAt: new Date().toISOString() })
    editor.commands.setContent(withoutMissing(version.body, draftRef.current.attachments))
    set({ title: version.title })
  }

  const addRows = [
    // Only touch devices open the camera from a file field.
    ...(matchMedia('(pointer: coarse)').matches ? [{ icon: 'camera', label: t.takePhoto, onClick: () => cameraInput.current.click() }] : []),
    { icon: 'image', label: t.addImage, onClick: () => mediaInput.current.click() },
    { icon: 'attach', label: t.attach, onClick: () => fileInput.current.click() },
  ]

  const moreRows = [
    { icon: 'folderMove', label: t.moveTo, onClick: () => setPopover('folder') },
    { icon: 'label', label: t.addLabel, onClick: () => setPopover('labels') },
    ...(isNew ? [] : [{ icon: 'history', label: t.history, onClick: () => setPopover('history') }]),
    { icon: draft.archived ? 'unarchive' : 'archive', label: draft.archived ? t.unarchive : t.archiveAction, onClick: () => onAction('archive', draftRef.current) },
    ...(isNew ? [] : [{ icon: 'trash', label: t.delete, danger: true, onClick: () => onAction('trash', draftRef.current) }]),
  ]

  const placed = placedInHtml(draft.body)
  const attachmentActions = (att) => {
    if (readOnly) return []
    const can = canMove(editor, att.id)
    const place = placed.has(att.id)
      ? [{ icon: 'moveUp', label: t.moveUp, disabled: !can.up, stay: true, onClick: () => moveAttachment(editor, att.id, -1) },
        { icon: 'moveDown', label: t.moveDown, disabled: !can.down, stay: true, onClick: () => moveAttachment(editor, att.id, 1) }]
      : [{ icon: 'insert', label: t.insertInText, onClick: () => insertAttachments(editor, [att.id], usedText.current) }]
    return [...place, { icon: 'trash', label: t.removeAttachment, danger: true, onClick: () => {
      removeAttachment(editor, att.id)
      setDraft((d) => ({ ...d, attachments: d.attachments.filter((a) => a.id !== att.id) }))
    } }]
  }

  const labelById = Object.fromEntries(labels.map((l) => [l.id, l]))
  const folder = folders.find((f) => f.id === draft.folderId)
  const edited = new Date(note.updatedAt).toLocaleString(lang, { dateStyle: 'medium', timeStyle: 'short' })
  // The keyboard goes away first, so the sheet has the screen.
  const openSheet = (name) => () => { document.activeElement?.blur(); setPopover(name) }
  const closeSheet = () => setPopover(null)
  const keepFocus = (e) => e.preventDefault() // the keyboard stays open while the bar changes

  return (
    <div className={pane ? 'editor-pane' : 'modal-backdrop'} data-color={draft.color} onMouseDown={(e) => !pane && e.target === e.currentTarget && close()}>
      <div ref={box} className={`editor ${dragging ? 'dragging' : ''}`} role={pane ? 'region' : 'dialog'} aria-modal={pane ? undefined : true} aria-label={draft.title || t.newNote}
        onDragOver={(e) => { if (!readOnly && e.dataTransfer.types.includes('Files')) { e.preventDefault(); setDragging(true) } }}
        onDragLeave={(e) => { if (!e.currentTarget.contains(e.relatedTarget)) setDragging(false) }}
        onDrop={(e) => { e.preventDefault(); setDragging(false); attach([...e.dataTransfer.files]) }}>
        <div className="editor-bar">
          {pane
            ? <button className={`focus-btn ${focus ? 'on' : ''}`} onClick={() => setFocus(!focus)}><Icon name={focus ? 'shrink' : 'expand'} size={20} /> {focus ? t.leaveFocus : t.focusMode}</button>
            : <button className="icon-btn back-icon" onClick={close} disabled={busy} title={t.close} aria-label={t.close}><Icon name="back" /></button>}
          {readOnly ? (
            <>
              <button className="icon-btn" onClick={() => onAction('restore', draft)} title={t.restore} aria-label={t.restore}><Icon name="restore" /></button>
              <button className="icon-btn" onClick={() => onAction('deleteForever', draft)} title={t.deleteForever} aria-label={t.deleteForever}><Icon name="deleteForever" /></button>
            </>
          ) : (
            <>
              <button className={`icon-btn ${draft.quick ? 'on' : ''}`} onClick={() => set({ quick: !draft.quick })} aria-pressed={!!draft.quick}
                title={draft.quick ? t.removeQuick : t.addQuick} aria-label={draft.quick ? t.removeQuick : t.addQuick}><Icon name="zap" /></button>
              <button className={`icon-btn ${draft.pinned ? 'on' : ''}`} onClick={() => set({ pinned: !draft.pinned, ...(draft.pinned ? {} : { archived: false }) })} aria-pressed={draft.pinned}
                title={draft.pinned ? t.unpin : t.pin} aria-label={draft.pinned ? t.unpin : t.pin}><Icon name="pin" /></button>
              <button className="icon-btn" onClick={openSheet('more')}
                title={t.moreOptions} aria-label={t.moreOptions} aria-haspopup="dialog"><Icon name="more" /></button>
            </>
          )}
        </div>
        <div className="editor-scroll">
          <div className="editor-head">
            <TitleField value={draft.title} onChange={(title) => set({ title })} placeholder={t.title} readOnly={readOnly} autoFocus={isNew} onLabelTyped={setTyped} />
          </div>
          <div className="editor-meta">
            <button type="button" onClick={openSheet('folder')} aria-haspopup="dialog" disabled={readOnly} title={t.moveTo}>
              <Icon name={folder ? 'folder' : 'inbox'} size={18} /> <bdi>{folder ? folder.name : t.inbox}</bdi>
            </button>
            {!isNew && <button type="button" onClick={openSheet('history')} title={t.history}>{edited}</button>}
          </div>
          <AttachmentsProvider attachments={draft.attachments} actions={attachmentActions} t={t} lang={lang}>
            <EditorContent editor={editor} className="editor-body" />
            <AttachmentPanel placed={placed} />
          </AttachmentsProvider>
          {links.length > 0 && (
            <LinkCards links={links} previews={previews} t={t}
              onHide={readOnly ? undefined : (key) => setDraft((d) => ({ ...d, hiddenLinks: [...(d.hiddenLinks || []), key] }))} />
          )}
          {draft.labels.some((id) => labelById[id]) && (
            <div className="chips">
              {draft.labels.filter((id) => labelById[id]).map((id) => (
                <LabelChip key={id} label={labelById[id]} removeLabel={t.remove}
                  onRemove={readOnly ? undefined : () => set({ labels: draft.labels.filter((x) => x !== id) })} />
              ))}
            </div>
          )}
        </div>
        {busy && <div className="busy-bar">{t.attaching}</div>}
        {!readOnly && (
          <div className="editor-foot">
            {!pane && showFormat && editor && <button className="icon-btn" onMouseDown={keepFocus} onClick={() => setShowFormat(false)} title={t.backToTools} aria-label={t.backToTools}><Icon name="close" /></button>}
            {(pane || !showFormat) && <button className="icon-btn" onClick={openSheet('add')} title={t.add} aria-label={t.add} aria-haspopup="dialog"><Icon name="plus" /></button>}
            {editor && (pane || showFormat) && <Toolbar editor={editor} t={t} />}
            {editor && !pane && !showFormat && (
              <>
                <button className="icon-btn" onMouseDown={keepFocus} onClick={() => setShowFormat(true)} title={t.textFormat} aria-label={t.textFormat}><Icon name="textFormat" /></button>
                <QuickTools editor={editor} t={t} chain={() => editor.chain().focus(usedText.current ? null : 'end')} />
              </>
            )}
            {(pane || !showFormat) && <button className="icon-btn" onClick={openSheet('color')} title={t.color} aria-label={t.color} aria-haspopup="dialog"><Icon name="palette" /></button>}
          </div>
        )}
        <input ref={mediaInput} type="file" accept="image/*,video/*" multiple hidden onChange={(e) => pick(e.target)} />
        <input ref={cameraInput} type="file" accept="image/*" capture="environment" hidden onChange={(e) => pick(e.target)} />
        <input ref={fileInput} type="file" multiple hidden onChange={(e) => pick(e.target)} />
        {dragging && <div className="drop-overlay"><Icon name="attach" size={40} /><span>{t.dropHere}</span></div>}
        {typed && <LabelSuggest typed={typed} labels={labels} onPick={pickLabel} onClose={() => setTyped(null)} t={t} />}
        {popover === 'add' && <Sheet label={t.add} rows={addRows} onClose={closeSheet} />}
        {popover === 'more' && <Sheet label={t.moreOptions} rows={moreRows} onClose={closeSheet} />}
        {popover === 'history' && (
          <HistoryDialog noteId={note.id} t={t} lang={lang} onRestore={readOnly ? undefined : restoreVersion} onClose={closeSheet} />
        )}
        {popover === 'color' && (
          <ColorPicker value={draft.color} t={t} onChange={(color) => set({ color })} onClose={closeSheet} />
        )}
        {popover === 'folder' && (
          <FolderPicker folders={folders} value={folder ? draft.folderId : null} t={t} onChange={(folderId) => set({ folderId })} onClose={closeSheet} />
        )}
        {popover === 'labels' && (
          <LabelPicker labels={labels} selected={draft.labels} t={t} onCreate={onCreateLabel} onChange={(ids) => set({ labels: ids })} onClose={closeSheet} />
        )}
      </div>
    </div>
  )
}
