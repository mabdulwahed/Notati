import { useState } from 'react'
import Icon from './Icon.jsx'
import { useFileUrl, openFile, formatSize, NotHereError } from '../attachments.js'
import { useBack } from '../back.js'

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

// Attachment area inside the editor: a media grid for images and videos, then a list of files.
export function AttachmentPanel({ attachments, onRemove, readOnly, t, lang }) {
  const [viewing, setViewing] = useState(null)
  const media = attachments.filter((a) => a.type !== 'file')
  const files = attachments.filter((a) => a.type === 'file')
  if (!attachments.length) return null

  return (
    <div className="attachments" onClick={(e) => e.stopPropagation()}>
      {media.length > 0 && (
        <div className={`media-grid count-${Math.min(media.length, 3)}`}>
          {media.map((a) => (
            <div key={a.id} className="media-item">
              <button className="media-open" onClick={() => setViewing(a)} aria-label={a.name}><Thumb att={a} /></button>
              {!readOnly && (
                <button className="remove-att" onClick={() => onRemove(a.id)} title={t.remove} aria-label={t.remove}><Icon name="close" size={14} /></button>
              )}
            </div>
          ))}
        </div>
      )}
      {files.map((a) => (
        <div key={a.id} className="file-row">
          <button className="file-open" onClick={() => open(a, t)} title={t.download}>
            <span className="file-icon"><Icon name="file" size={20} /><small>{a.name.split('.').pop().slice(0, 4).toUpperCase()}</small></span>
            <span className="file-meta"><span className="file-name" dir="auto">{a.name}</span><small>{formatSize(a.size, lang)}</small></span>
          </button>
          {!readOnly && (
            <button className="icon-btn small" onClick={() => onRemove(a.id)} title={t.remove} aria-label={t.remove}><Icon name="close" size={16} /></button>
          )}
        </div>
      ))}
      {viewing && <Lightbox att={viewing} onClose={() => setViewing(null)} t={t} />}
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
