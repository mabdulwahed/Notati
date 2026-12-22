import { useEffect, useLayoutEffect, useRef, useState } from 'react'
import Icon from './Icon.jsx'
import ColorPicker from './ColorPicker.jsx'
import LabelPicker from './LabelPicker.jsx'
import FolderPicker from './FolderPicker.jsx'
import { useNoteEditor, EditorContent, Toolbar } from './RichEditor.jsx'
import { AttachmentPanel, AttachmentsProvider } from './Attachments.jsx'
import { canMove, insertAttachments, moveAttachment, placedInHtml, removeAttachment, withoutMissing } from './InlineAttachment.jsx'
import { addFiles } from '../attachments.js'
import TitleField from './TitleField.jsx'
import Sheet from './Sheet.jsx'
import HistoryDialog from './HistoryDialog.jsx'
import { keepVersion } from '../db.js'
import LabelChip from './LabelChip.jsx'
import { folderIcon } from '../meta.js'
import { useBack } from '../back.js'
import { editorShown } from '../morph.js'
import { shownLinks } from '../previews.js'
import { LinkCards } from './LinkCards.jsx'

export default function NoteEditor({ note, labels, folders, t, lang, onClose, onAutosave, onCreateLabel, onAction, isNew, openDraft, previews }) {
  const [draft, setDraft] = useState(note)
  const [popover, setPopover] = useState(null) // 'color' | 'labels' | 'folder' | 'add' | 'menu' | 'history'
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
  useLayoutEffect(() => editorShown(box.current), [])

  useBack(true, close)
  useBack(!!popover && !['add', 'menu', 'history'].includes(popover), () => setPopover(null))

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
      else if (!busy) onClose(draftRef.current)
    }
    addEventListener('keydown', onKey)
    return () => removeEventListener('keydown', onKey)
  }, [popover, busy, onClose])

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
  const editor = useNoteEditor({
    value: note.body, placeholder: t.body, readOnly,
    onChange: (body, text) => set({ body, text }),
    onFiles: (files) => attachRef.current(files),
    onFocus: () => { usedText.current = true },
    hasAttachment: (id) => draftRef.current.attachments.some((a) => a.id === id),
  })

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
  const menuRows = [
    { icon: draft.archived ? 'unarchive' : 'archive', label: draft.archived ? t.unarchive : t.archiveAction, onClick: () => onAction('archive', draftRef.current) },
    ...(isNew ? [] : [
      { icon: 'history', label: t.history, onClick: () => setPopover('history') },
      { icon: 'trash', label: t.delete, danger: true, onClick: () => onAction('trash', draftRef.current) },
    ]),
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
  const edited = new Date(note.updatedAt).toLocaleString(lang, { dateStyle: 'long', timeStyle: 'short' })
  const togglePopover = (name) => (e) => { e.stopPropagation(); setPopover(popover === name ? null : name) }
  const keepFocus = (e) => e.preventDefault() // the keyboard stays open while the bar changes

  return (
    <div className="modal-backdrop" onMouseDown={(e) => e.target === e.currentTarget && close()}>
      <div ref={box} className={`editor note-${draft.color} ${dragging ? 'dragging' : ''}`} role="dialog" aria-modal="true"
        onClick={() => setPopover(null)}
        onDragOver={(e) => { if (!readOnly && e.dataTransfer.types.includes('Files')) { e.preventDefault(); setDragging(true) } }}
        onDragLeave={(e) => { if (!e.currentTarget.contains(e.relatedTarget)) setDragging(false) }}
        onDrop={(e) => { e.preventDefault(); setDragging(false); attach([...e.dataTransfer.files]) }}>
        <div className="editor-bar">
          <button className="icon-btn back-icon" onClick={close} disabled={busy} title={t.close} aria-label={t.close}><Icon name="back" /></button>
          {readOnly ? (
            <>
              <button className="icon-btn" onClick={() => onAction('restore', draft)} title={t.restore} aria-label={t.restore}><Icon name="restore" /></button>
              <button className="icon-btn" onClick={() => onAction('deleteForever', draft)} title={t.deleteForever} aria-label={t.deleteForever}><Icon name="deleteForever" /></button>
            </>
          ) : (
            <>
              <button className={`icon-btn ${draft.pinned ? 'on' : ''}`} onClick={() => set({ pinned: !draft.pinned })}
                title={draft.pinned ? t.unpin : t.pin} aria-label={draft.pinned ? t.unpin : t.pin}>
                <Icon name="pin" />
              </button>
              <button className="icon-btn" onClick={(e) => { e.stopPropagation(); document.activeElement?.blur(); setPopover('menu') }}
                title={t.noteMenu} aria-label={t.noteMenu} aria-haspopup="dialog"><Icon name="moreAcross" /></button>
            </>
          )}
        </div>
        <div className="editor-scroll">
          <button type="button" className="edited" disabled={isNew} title={t.history} aria-label={`${t.edited} ${edited}`}
            onClick={(e) => { e.stopPropagation(); document.activeElement?.blur(); setPopover('history') }}>{edited}</button>
          <div className="editor-head">
            <TitleField value={draft.title} onChange={(title) => set({ title })} placeholder={t.title} readOnly={readOnly} autoFocus={isNew} />
          </div>
          <AttachmentsProvider attachments={draft.attachments} actions={attachmentActions} t={t} lang={lang}>
            <EditorContent editor={editor} className="editor-body" />
            <AttachmentPanel placed={placed} />
          </AttachmentsProvider>
          {links.length > 0 && (
            <LinkCards links={links} previews={previews} t={t}
              onHide={readOnly ? undefined : (key) => setDraft((d) => ({ ...d, hiddenLinks: [...(d.hiddenLinks || []), key] }))} />
          )}
          {(draft.labels.some((id) => labelById[id]) || folder) && (
            <div className="chips">
              {folder && <span className="chip folder-chip" dir="auto"><Icon name={folderIcon(folder)} size={13} /> {folder.name}</span>}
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
            {showFormat && editor ? (
              <>
                <button className="icon-btn" onMouseDown={keepFocus} onClick={() => setShowFormat(false)} title={t.backToTools} aria-label={t.backToTools}><Icon name="close" /></button>
                <Toolbar editor={editor} t={t} />
              </>
            ) : (
              <>
                <button className="icon-btn" onClick={(e) => { e.stopPropagation(); document.activeElement?.blur(); setPopover('add') }} title={t.add} aria-label={t.add} aria-haspopup="dialog"><Icon name="plus" /></button>
                <button className="icon-btn" onMouseDown={keepFocus} onClick={() => setShowFormat(true)} title={t.textFormat} aria-label={t.textFormat}><Icon name="textFormat" /></button>
                <button className="icon-btn" onMouseDown={keepFocus} onClick={() => editor.chain().focus(usedText.current ? null : 'end').toggleTaskList().run()} title={t.format.task} aria-label={t.format.task}><Icon name="taskList" /></button>
                <button className="icon-btn" onClick={togglePopover('color')} title={t.color} aria-label={t.color}><Icon name="palette" /></button>
                <button className="icon-btn" onClick={togglePopover('folder')} title={t.moveTo} aria-label={t.moveTo}><Icon name="folderMove" /></button>
                <button className="icon-btn" onClick={togglePopover('labels')} title={t.addLabel} aria-label={t.addLabel}><Icon name="label" /></button>
              </>
            )}
          </div>
        )}
        <input ref={mediaInput} type="file" accept="image/*,video/*" multiple hidden onChange={(e) => pick(e.target)} />
        <input ref={cameraInput} type="file" accept="image/*" capture="environment" hidden onChange={(e) => pick(e.target)} />
        <input ref={fileInput} type="file" multiple hidden onChange={(e) => pick(e.target)} />
        {dragging && <div className="drop-overlay"><Icon name="attach" size={40} /><span>{t.dropHere}</span></div>}
        {popover === 'add' && <Sheet label={t.add} rows={addRows} onClose={() => setPopover(null)} />}
        {popover === 'menu' && <Sheet label={t.noteMenu} rows={menuRows} onClose={() => setPopover(null)} />}
        {popover === 'history' && (
          <HistoryDialog noteId={note.id} t={t} lang={lang} onRestore={readOnly ? undefined : restoreVersion} onClose={() => setPopover(null)} />
        )}
        {popover === 'color' && (
          <div className="popover editor-popover"><ColorPicker value={draft.color} t={t} onChange={(c) => set({ color: c })} /></div>
        )}
        {popover === 'folder' && (
          <div className="popover editor-popover">
            <FolderPicker folders={folders} value={folder ? draft.folderId : null} t={t} onChange={(id) => { set({ folderId: id }); setPopover(null) }} />
          </div>
        )}
        {popover === 'labels' && (
          <div className="popover editor-popover">
            <LabelPicker labels={labels} selected={draft.labels} t={t} onCreate={onCreateLabel} onChange={(ids) => set({ labels: ids })} />
          </div>
        )}
      </div>
    </div>
  )
}
