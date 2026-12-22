import { useEffect, useState } from 'react'
import Icon from './Icon.jsx'
import { AR_FONTS, EN_FONTS, PREVIEWS, SYSTEM } from '../meta.js'
import BackupSection from './BackupSection.jsx'
import { lastSyncText } from './SyncButton.jsx'
import { storageUse, formatSize } from '../attachments.js'
import { wifiOnly } from '../sync/files.js'

// Loads every font option once so each choice can be shown in its own typeface.
function usePreviewFonts() {
  useEffect(() => {
    if (document.getElementById('notati-font-previews')) return
    const all = { ...AR_FONTS, ...EN_FONTS }
    const link = document.createElement('link')
    link.id = 'notati-font-previews'
    link.rel = 'stylesheet'
    link.href = 'https://fonts.googleapis.com/css2?' +
      Object.entries(all).filter(([, w]) => w).map(([f, w]) => `family=${f.replace(/ /g, '+')}:wght@${w}`).join('&') + '&display=swap'
    document.head.append(link)
  }, [])
}

export default function SettingsDialog({ t, theme, setTheme, lang, setLang, fonts, setFonts, preview, setPreview, sync, onRestored, onClose }) {
  usePreviewFonts()
  const [wifi, setWifi] = useState(wifiOnly)
  const [use, setUse] = useState(null)
  useEffect(() => { storageUse().then(setUse).catch((e) => console.error('storage size failed', e)) }, [sync.lastSync])
  const fontStyle = (f) => ({ fontFamily: f === SYSTEM ? 'system-ui' : `'${f}'` })
  const fontName = (f) => (f === SYSTEM ? t.systemFont : f)
  const Option = ({ on, onClick, children, style }) => (
    <button className={`option ${on ? 'on' : ''}`} aria-pressed={on} onClick={onClick} style={style}>
      {children}{on && <Icon name="check" size={16} />}
    </button>
  )

  return (
    <div className="modal-backdrop" onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div className="dialog settings" role="dialog" aria-modal="true" aria-label={t.settings}>
        <h2>{t.settings}</h2>

        <h3>{t.sync.title}</h3>
        <div className="account-box">
          {sync.account ? (
            <>
              <div className="account-row">
                <span className="avatar">{(sync.account.name || sync.account.username || '?').trim()[0]}</span>
                <div className="account-meta">
                  <strong dir="auto">{sync.account.name}</strong>
                  <span dir="ltr">{sync.account.username}</span>
                </div>
              </div>
              <div className="account-status">
                <span>
                  {sync.status === 'idle' ? `${t.sync.lastSync}: ${lastSyncText(sync.lastSync, t, lang)}` : t.sync.states[sync.status] || ''}
                </span>
                <div className="account-actions">
                  <button className="text-btn" onClick={sync.syncNow} disabled={sync.status === 'syncing'}>
                    <Icon name="refresh" size={16} /> {t.sync.syncNow}
                  </button>
                  <button className="text-btn danger" onClick={() => confirm(t.sync.signOutConfirm) && sync.signOut()}>{t.sync.signOut}</button>
                </div>
              </div>
              <label className="switch-row">
                <input type="checkbox" checked={wifi} onChange={(e) => {
                  localStorage.setItem('notati.wifiOnly', e.target.checked ? '1' : '0'); setWifi(e.target.checked)
                }} />
                <span><strong>{t.sync.wifiOnly}</strong><small>{t.sync.wifiOnlyHint}</small></span>
              </label>
              {sync.upload && <p className="account-note">{t.sync.uploading} {sync.upload.name} · {sync.upload.pct}%</p>}
              {!!sync.waiting && <p className="account-note">{t.sync.waiting(sync.waiting)}</p>}
            </>
          ) : (
            <>
              <p className="account-note">{t.sync.intro}</p>
              <button className="ms-btn" onClick={sync.signIn}><Icon name="microsoft" size={18} /> {t.sync.signIn}</button>
              {sync.error && <p className="account-error">{sync.error}</p>}
            </>
          )}
        </div>

        <h3>{t.storage}</h3>
        <dl className="storage">
          <div><dt>{t.storageNotes(use?.notes ?? 0)}</dt><dd>{use ? formatSize(use.noteBytes, lang) : '…'}</dd></div>
          <div><dt>{t.storageFiles(use?.files ?? 0)}</dt><dd>{use ? formatSize(use.fileBytes, lang) : '…'}</dd></div>
          <div className="total"><dt>{t.storageTotal}</dt><dd>{use ? formatSize(use.noteBytes + use.fileBytes, lang) : '…'}</dd></div>
        </dl>

        <BackupSection t={t} lang={lang} onRestored={onRestored} />

        <p className="account-note device-note">{t.deviceSettings}</p>
        <h3>{t.theme}</h3>
        <div className="option-row">
          <Option on={theme === 'light'} onClick={() => setTheme('light')}><Icon name="sun" size={18} /> {t.lightMode}</Option>
          <Option on={theme === 'dark'} onClick={() => setTheme('dark')}><Icon name="moon" size={18} /> {t.darkMode}</Option>
        </div>

        <h3>{t.interfaceLang}</h3>
        <div className="option-row">
          <Option on={lang === 'ar'} onClick={() => setLang('ar')}>العربية</Option>
          <Option on={lang === 'en'} onClick={() => setLang('en')}>English</Option>
        </div>

        <h3>{t.previewSize}</h3>
        <div className="option-row wrap">
          {PREVIEWS.map((p) => <Option key={p} on={preview === p} onClick={() => setPreview(p)}>{t.previews[p]}</Option>)}
        </div>

        <h3>{t.arabicFont}</h3>
        <div className="font-list">
          {Object.keys(AR_FONTS).map((f) => (
            <Option key={f} on={fonts.ar === f} onClick={() => setFonts({ ...fonts, ar: f })} style={fontStyle(f)}>
              <span className="font-sample" dir="rtl">أبجد هوز</span><span className="font-name">{fontName(f)}</span>
            </Option>
          ))}
        </div>

        <h3>{t.englishFont}</h3>
        <div className="font-list">
          {Object.keys(EN_FONTS).map((f) => (
            <Option key={f} on={fonts.en === f} onClick={() => setFonts({ ...fonts, en: f })} style={fontStyle(f)}>
              <span className="font-sample" dir="ltr">Aa Bb Cc</span><span className="font-name">{fontName(f)}</span>
            </Option>
          ))}
        </div>

        <p className="font-preview" dir="auto">{t.fontPreview}</p>
        <div className="dialog-foot"><button className="text-btn" onClick={onClose}>{t.done}</button></div>
      </div>
    </div>
  )
}
