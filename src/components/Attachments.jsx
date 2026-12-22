import { createContext, useContext, useState } from 'react'
import Icon from './Icon.jsx'
import { useFileUrl, openFile, formatSize, NotHereError } from '../attachments.js'
import { useBack } from '../back.js'
import { useLongPress } from '../longPress.js'
import Sheet, { useEscape } from './Sheet.jsx'

const open = (att, t) => openFile(att).catch((e) => {
  console.error('open file failed', e)
  alert(e instanceof NotHereError ? (att.uploaded ? t.fileOffline : t.fileElsewhere) : t.openFailed)
})

// `sharp` shows the full image where it is already on this device, and never downloads it just for that.
export function Thumb({ att, className = '', sharp = false }) {
  const thumb = useFileUrl(att, 'thumb')
  const full = useFileUrl(att, 'local', sharp && att.type === 'image')
  const { url, state } = full.url ? full : thumb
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

// Shared by attachments inside the text and under it: which files the note has, and what a tap or long press does.
const Context = createContext(null)

// `actions(att)` gives the menu's extra rows: in the form Sheet takes.
export function AttachmentsProvider({ attachments, actions, t, lang, children }) {
  const [viewing, setViewing] = useState(null)
  const [menu, setMenu] = useState(null)
  const show = (a) => (a.type === 'file' ? open(a, t) : setViewing(a))
  return (
    <Context.Provider value={{ attachments, show, setMenu, t, lang }}>
      {children}
      <div onClick={(e) => e.stopPropagation()}>
        {viewing && <Lightbox att={viewing} onClose={() => setViewing(null)} t={t} />}
        {menu && (
          <Sheet title={menu.name} note={formatSize(menu.size, lang)} onClose={() => setMenu(null)}
            rows={[{ icon: 'download', label: t.open, onClick: () => show(menu) }, ...actions(menu)]} />
        )}
      </div>
    </Context.Provider>
  )
}

// Attachments that are not placed in the text: images and videos in one row, then a line for each file.
export function AttachmentPanel({ placed }) {
  const rest = useContext(Context).attachments.filter((a) => !placed.has(a.id))
  const media = rest.filter((a) => a.type !== 'file')
  if (!rest.length) return null
  return (
    <div className="attachments" onClick={(e) => e.stopPropagation()}>
      {media.length > 0 && (
        <div className="media-strip">
          {media.map((a) => <Attachment key={a.id} att={a} className="media-open" label={a.name}><Thumb att={a} /></Attachment>)}
        </div>
      )}
      {rest.filter((a) => a.type === 'file').map((a) => <FileLine key={a.id} att={a} />)}
    </div>
  )
}

// One attachment between the lines of the text.
export function InlineAttachment({ id }) {
  const { attachments, t } = useContext(Context)
  const att = attachments.find((a) => a.id === id)
  if (!att) return <div className="inline-missing">{t.attachmentGone}</div>
  if (att.type === 'file') return <FileLine att={att} />
  return <Attachment att={att} className="inline-media" label={att.name}><Thumb att={att} sharp /></Attachment>
}

function FileLine({ att }) {
  const { lang } = useContext(Context)
  const ext = extension(att.name)
  return (
    <Attachment att={att} className="file-line">
      <span className={`file-kind ${KINDS[ext] || ''}`}>{ext || <Icon name="file" size={16} />}</span>
      <span className="file-name" dir="auto">{att.name}</span>
      <small>{formatSize(att.size, lang)}</small>
    </Attachment>
  )
}

// A long press or right click opens a menu with the full name and what can be done with the file.
function Attachment({ att, className, label, children }) {
  const { show, setMenu } = useContext(Context)
  const press = useLongPress(() => show(att), () => { document.activeElement?.blur(); setMenu(att) })
  return <button type="button" className={className} aria-label={label} aria-haspopup="dialog" {...press}>{children}</button>
}

function Lightbox({ att, onClose, t }) {
  const { url, state } = useFileUrl(att, 'blob')
  useBack(true, onClose)
  useEscape(onClose)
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
