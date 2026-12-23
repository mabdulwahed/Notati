import { useCallback, useEffect, useState } from 'react'
import { createPortal } from 'react-dom'
import Icon from './Icon.jsx'
import { subscribeDialogs } from '../dialogs.js'
import { useBack } from '../back.js'
import { useEscape } from './Sheet.jsx'

// Renders queued confirm/alert dialogs using the app's Material 3 dialog styling.
export default function DialogHost({ t }) {
  const [queue, setQueue] = useState([])
  const current = queue[0] || null

  useEffect(() => subscribeDialogs((entry) => setQueue((q) => [...q, entry])), [])

  const close = useCallback((result) => {
    if (!current) return
    setQueue((q) => q.slice(1))
    current.resolve(result)
  }, [current])

  useBack(!!current, () => close(false))
  useEscape(() => { if (current) close(false) })

  if (!current) return null
  const isConfirm = current.kind === 'confirm'
  const okLabel = current.okLabel || (isConfirm ? t.confirm : t.ok)
  const cancelLabel = current.cancelLabel || t.cancel

  return createPortal(
    <div className="modal-backdrop center dialog-top" onClick={(e) => e.stopPropagation()}
      onMouseDown={(e) => { e.stopPropagation(); if (e.target === e.currentTarget) close(false) }}>
      <div className={`dialog confirm-dialog ${current.icon ? 'with-icon' : ''}`} role={isConfirm ? 'alertdialog' : 'dialog'} aria-modal="true" aria-describedby="app-dialog-msg">
        {current.icon && (
          <span className={`confirm-icon ${current.danger ? 'danger' : ''}`} aria-hidden="true">
            <Icon name={current.icon} size={24} />
          </span>
        )}
        {current.title && <h2 className="confirm-title">{current.title}</h2>}
        <p id="app-dialog-msg" className="confirm-msg">{current.message}</p>
        <div className="dialog-foot">
          {isConfirm && (
            <button type="button" className="text-btn" onClick={() => close(false)}>{cancelLabel}</button>
          )}
          <button type="button" className={`text-btn ${current.danger ? 'danger' : ''}`} autoFocus onClick={() => close(true)}>
            {okLabel}
          </button>
        </div>
      </div>
    </div>,
    document.querySelector('.app') || document.body,
  )
}
