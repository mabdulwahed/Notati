import { useEffect, useRef, useState } from 'react'
import Icon from './Icon.jsx'
import ColorPicker from './ColorPicker.jsx'
import LabelPicker from './LabelPicker.jsx'

export default function NoteEditor({ note, labels, t, onClose, onCreateLabel, onAction, isNew }) {
  const [draft, setDraft] = useState(note)
  const [popover, setPopover] = useState(null) // 'color' | 'labels'
  const bodyRef = useRef()
  const readOnly = note.trashed
  const set = (patch) => setDraft((d) => ({ ...d, ...patch }))
  const close = () => onClose(draft)

  // Grow the textarea with its content.
  useEffect(() => {
    const el = bodyRef.current
    if (el) { el.style.height = 'auto'; el.style.height = `${el.scrollHeight}px` }
  }, [draft.body])

  useEffect(() => {
    const onKey = (e) => { if (e.key === 'Escape') { if (popover) setPopover(null); else onClose(draft) } }
    addEventListener('keydown', onKey)
    return () => removeEventListener('keydown', onKey)
  }, [draft, popover, onClose])

  const labelName = Object.fromEntries(labels.map((l) => [l.id, l.name]))
  const edited = new Date(note.updatedAt).toLocaleString(document.documentElement.lang === 'ar' ? 'ar' : 'en', { dateStyle: 'medium', timeStyle: 'short' })

  return (
    <div className="modal-backdrop" onMouseDown={(e) => e.target === e.currentTarget && close()}>
      <div className={`editor note-${draft.color}`} role="dialog" aria-modal="true" onClick={() => setPopover(null)}>
        <div className="editor-head">
          <input className="editor-title" value={draft.title} onChange={(e) => set({ title: e.target.value })}
            placeholder={t.title} dir="auto" readOnly={readOnly} autoFocus={isNew} />
          {!readOnly && (
            <button className={`icon-btn ${draft.pinned ? 'on' : ''}`} onClick={() => set({ pinned: !draft.pinned })}
              title={draft.pinned ? t.unpin : t.pin} aria-label={draft.pinned ? t.unpin : t.pin}>
              <Icon name="pin" />
            </button>
          )}
        </div>
        <textarea ref={bodyRef} className="editor-body" value={draft.body} onChange={(e) => set({ body: e.target.value })}
          placeholder={t.body} dir="auto" readOnly={readOnly} rows={3} />
        {draft.labels.length > 0 && (
          <div className="chips">
            {draft.labels.filter((id) => labelName[id]).map((id) => (
              <span key={id} className="chip" dir="auto">
                {labelName[id]}
                {!readOnly && (
                  <button onClick={() => set({ labels: draft.labels.filter((x) => x !== id) })} aria-label={t.delete}>
                    <Icon name="close" size={12} />
                  </button>
                )}
              </span>
            ))}
          </div>
        )}
        {!isNew && <div className="edited">{t.edited} {edited}</div>}
        <div className="editor-foot">
          <div className="editor-tools">
            {readOnly ? (
              <>
                <button className="icon-btn" onClick={() => onAction('restore', draft)} title={t.restore} aria-label={t.restore}><Icon name="restore" /></button>
                <button className="icon-btn" onClick={() => onAction('deleteForever', draft)} title={t.deleteForever} aria-label={t.deleteForever}><Icon name="deleteForever" /></button>
              </>
            ) : (
              <>
                <button className="icon-btn" onClick={(e) => { e.stopPropagation(); setPopover(popover === 'color' ? null : 'color') }} title={t.color} aria-label={t.color}><Icon name="palette" /></button>
                <button className="icon-btn" onClick={(e) => { e.stopPropagation(); setPopover(popover === 'labels' ? null : 'labels') }} title={t.addLabel} aria-label={t.addLabel}><Icon name="label" /></button>
                <button className="icon-btn" onClick={() => onAction('archive', draft)} title={draft.archived ? t.unarchive : t.archiveAction} aria-label={draft.archived ? t.unarchive : t.archiveAction}><Icon name={draft.archived ? 'unarchive' : 'archive'} /></button>
                {!isNew && <button className="icon-btn" onClick={() => onAction('trash', draft)} title={t.delete} aria-label={t.delete}><Icon name="trash" /></button>}
              </>
            )}
          </div>
          <button className="text-btn" onClick={close}>{t.close}</button>
        </div>
        {popover === 'color' && (
          <div className="popover editor-popover"><ColorPicker value={draft.color} t={t} onChange={(c) => set({ color: c })} /></div>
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
