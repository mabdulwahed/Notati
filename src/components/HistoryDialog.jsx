import { useEffect, useMemo, useState } from 'react'
import Icon from './Icon.jsx'
import { getVersions } from '../db.js'
import { cleanHtml } from '../sanitize.js'
import { useBack } from '../back.js'
import { useEscape } from './Sheet.jsx'

// Earlier texts of a note. Picking one shows it, with a button to bring it back.
export default function HistoryDialog({ noteId, t, lang, onRestore, onClose }) {
  const [versions, setVersions] = useState(null)
  const [open, setOpen] = useState(null)
  const back = () => (open ? setOpen(null) : onClose())
  useBack(true, onClose)
  useBack(!!open, () => setOpen(null))
  useEscape(back)
  useEffect(() => { getVersions(noteId).then(setVersions) }, [noteId])
  const html = useMemo(() => open && cleanHtml(open.body), [open])
  const when = (v) => new Date(v.at).toLocaleString(lang, { dateStyle: 'medium', timeStyle: 'short' })

  return (
    <div className="modal-backdrop center" onClick={(e) => e.stopPropagation()} onMouseDown={(e) => { e.stopPropagation(); if (e.target === e.currentTarget) onClose() }}>
      <div className="dialog history" role="dialog" aria-modal="true" aria-label={t.history}>
        <h2>{open ? when(open) : t.history}</h2>
        {!open && versions?.length === 0 && <p className="menu-note">{t.historyEmpty}</p>}
        {!open && versions?.length > 0 && (
          <div className="history-list">
            {versions.map((v) => (
              <button key={v.id} type="button" className="history-row" onClick={() => setOpen(v)}>
                <strong>{when(v)}</strong>
                <span dir="auto">{[v.title, v.text].filter((x) => x.trim()).join(' · ').slice(0, 200)}</span>
              </button>
            ))}
          </div>
        )}
        {open && (
          <div className="history-text">
            {open.title && <h3 dir="auto">{open.title}</h3>}
            <div className="rich-preview" dangerouslySetInnerHTML={{ __html: html }} />
          </div>
        )}
        {!open && <p className="menu-note">{t.historyDevice}</p>}
        <div className="dialog-foot">
          <button className="text-btn" onClick={back}>{open ? t.goBack : t.close}</button>
          {open && onRestore && <button className="text-btn" onClick={() => { onRestore(open); onClose() }}><Icon name="restore" size={18} /> {t.restoreVersion}</button>}
        </div>
      </div>
    </div>
  )
}
