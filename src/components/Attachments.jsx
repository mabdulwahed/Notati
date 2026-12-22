import { useEffect, useRef, useState } from 'react'
import Icon from './Icon.jsx'
import { useFileUrl, openFile, formatSize, NotHereError } from '../attachments.js'
import { useBack } from '../back.js'
import { useLongPress } from '../longPress.js'

const open = (att, t) => openFile(att).catch((e) => {
  console.error('open file failed', e)
  alert(e instanceof NotHereError ? (att.uploaded ? t.fileOffline : t.fileElsewhere) : t.openFailed)
})

export function Thumb({ att, className = '' }) {
  const { url, state } = useFileUrl(att, 'thumb')
  return (
    <div className={`thumb ${className} ${state}`}>
      {url ? <img src={url} alt={att.name} loading="lazy" />
        : <Icon name={state === 'missing' && !att.uploaded ? 'cloudOff' : att.type === 'video' ? 'play' : 'image'} size={28} />}
      {att.type === 'video' && url && <span className="play-badge"><Icon name="play" size={18} /></span>}
    </div>
  )
}

const extension = (name) => (name.includes('.') ? name.split('.').pop() : '').slice(0, 4).toUpperCase()
const KINDS = { PDF: 'pdf', XLS: 'sheet', XLSX: 'sheet', CSV: 'sheet', DOC: 'doc', DOCX: 'doc', PPT: 'slides', PPTX: 'slides' }

// Attachments under the note's text: images and videos in one row, then a line for each file.
// A long press or right click opens a menu with the file's full name and the remove action.
export function AttachmentPanel({ attachments, onRemove, readOnly, t, lang }) {
  const [viewing, setViewing] = useState(null)
  const [menu, setMenu] = useState(null)
  const media = attachments.filter((a) => a.type !== 'file')
  const files = attachments.filter((a) => a.type === 'file')
  if (!attachments.length) return null
  const show = (a) => (a.type === 'file' ? open(a, t) : setViewing(a))

  return (
    <div className="attachments" onClick={(e) => e.stopPropagation()}>
      {media.length > 0 && (
        <div className="media-strip">
          {media.map((a) => (
            <Attachment key={a.id} className="media-open" label={a.name} onOpen={() => show(a)} onHold={() => setMenu(a)}><Thumb att={a} /></Attachment>
          ))}
        </div>
      )}
      {files.map((a) => (
        <Attachment key={a.id} className="file-line" onOpen={() => show(a)} onHold={() => setMenu(a)}>
          <span className={`file-kind ${KINDS[extension(a.name)] || ''}`}>{extension(a.name) || <Icon name="file" size={16} />}</span>
          <span className="file-name" dir="auto">{a.name}</span>
          <small>{formatSize(a.size, lang)}</small>
        </Attachment>
      ))}
      {viewing && <Lightbox att={viewing} onClose={() => setViewing(null)} t={t} />}
      {menu && (
        <AttachmentMenu att={menu} t={t} lang={lang} onClose={() => setMenu(null)} onOpen={() => { setMenu(null); show(menu) }}
          onRemove={readOnly ? undefined : () => { setMenu(null); onRemove(menu.id) }} />
      )}
    </div>
  )
}

function Attachment({ className, label, onOpen, onHold, children }) {
  return <button className={className} aria-label={label} aria-haspopup="dialog" {...useLongPress(onOpen, onHold)}>{children}</button>
}

function AttachmentMenu({ att, t, lang, onOpen, onRemove, onClose }) {
  const openedAt = useRef(Date.now())
  useBack(true, onClose)
  // Escape closes the menu only, not the note behind it.
  useEffect(() => {
    const onKey = (e) => { if (e.key === 'Escape') { e.stopPropagation(); onClose() } }
    addEventListener('keydown', onKey, true)
    return () => removeEventListener('keydown', onKey, true)
  }, [onClose])
  return (
    // The finger that opened the menu may still be lifting, so ignore the backdrop for a moment.
    <div className="modal-backdrop center" onMouseDown={(e) => e.target === e.currentTarget && Date.now() - openedAt.current > 500 && onClose()}>
      <div className="dialog item-dialog" role="dialog" aria-modal="true" aria-label={att.name}>
        <h2><bdi>{att.name}</bdi></h2>
        <p className="menu-note">{formatSize(att.size, lang)}</p>
        <button className="menu-row" onClick={onOpen}><Icon name="download" size={20} /> {t.open}</button>
        {onRemove && <button className="menu-row danger" onClick={onRemove}><Icon name="trash" size={20} /> {t.removeAttachment}</button>}
      </div>
    </div>
  )
}

function Lightbox({ att, onClose, t }) {
  const { url, state } = useFileUrl(att, 'blob')
  useBack(true, onClose)
  return (
    <div className="lightbox" onClick={onClose} role="dialog" aria-modal="true" aria-label={att.name}>
      <div className="lightbox-bar" onClick={(e) => e.stopPropagation()}>
        <span dir="auto">{att.name}</span>
        <button className="icon-btn" onClick={() => open(att, t)} title={t.download} aria-label={t.download}><Icon name="download" /></button>
        <button className="icon-btn" onClick={onClose} title={t.close} aria-label={t.close}><Icon name="close" /></button>
      </div>
      {state === 'loading' && <div className="lightbox-msg"><span className="spin"><Icon name="refresh" /></span> {t.fileLoading}</div>}
      {state === 'missing' && <div className="lightbox-msg">{att.uploaded ? t.fileOffline : t.fileElsewhere}</div>}
      {url && (att.type === 'video'
        ? <video src={url} controls autoPlay playsInline onClick={(e) => e.stopPropagation()} />
        : <img src={url} alt={att.name} onClick={(e) => e.stopPropagation()} />)}
    </div>
  )
}
