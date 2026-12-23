import { useEffect, useState } from 'react'
import { useBack } from '../back.js'
import { useEscape } from './Sheet.jsx'
import SettingsRow from './SettingsRow.jsx'
import Icon from './Icon.jsx'
import Segmented from './Segmented.jsx'
import TextSize from './TextSize.jsx'
import ThemeDialog from './ThemeDialog.jsx'
import { AR_FONTS, EN_FONTS, PREVIEWS, SYSTEM } from '../meta.js'
import BackupSection from './BackupSection.jsx'
import { lastSyncText } from './SyncButton.jsx'
import { cacheUse, clearCache, storageUse, formatSize, freeKeptDownloads, keepUpTo, setKeepUpTo, KEEP_SIZES } from '../attachments.js'
import { isNative } from '../native.js'
import { wifiOnly } from '../sync/files.js'
import { confirmDialog } from '../dialogs.js'

// Loads every font option once so each choice can be shown in its own typeface.
function usePreviewFonts(enabled) {
  useEffect(() => {
    if (!enabled || document.getElementById('notati-font-previews')) return
    const all = { ...AR_FONTS, ...EN_FONTS }
    const link = document.createElement('link')
    link.id = 'notati-font-previews'
    link.rel = 'stylesheet'
    link.href = 'https://fonts.googleapis.com/css2?' +
      Object.entries(all).filter(([, w]) => w).map(([f, w]) => `family=${f.replace(/ /g, '+')}:wght@${w}`).join('&') + '&display=swap'
    document.head.append(link)
  }, [enabled])
}

// A longer list of choices. Picking one applies it and closes the list.
function ChoiceDialog({ title, options, value, onChange, onClose, t }) {
  useBack(true, onClose)
  return (
    <div className="modal-backdrop center" onMouseDown={(e) => { e.stopPropagation(); if (e.target === e.currentTarget) onClose() }}>
      <div className="dialog" role="dialog" aria-modal="true" aria-label={title}>
        <h2>{title}</h2>
        <div role="radiogroup" aria-label={title}>
          {options.map(({ key, text, sample, style }) => (
            <label key={key} className="radio-row">
              <input type="radio" name="choice" checked={value === key} onChange={() => onChange(key)} onClick={onClose} />
              <span className="set-text"><span>{text}</span>{sample && <span className="font-sample" style={style}>{sample}</span>}</span>
            </label>
          ))}
        </div>
        <div className="dialog-foot"><button className="text-btn" onClick={onClose}>{t.cancel}</button></div>
      </div>
    </div>
  )
}

export default function SettingsDialog({ t, theme, setTheme, look, setLook, lang, setLang, fonts, setFonts, textSize, setTextSize, preview, setPreview, sync, onRestored, onClose }) {
  const [choice, setChoice] = useState(null) // the open list: 'look' | 'preview' | 'ar' | 'en' | 'keep'
  usePreviewFonts(choice === 'ar' || choice === 'en')
  const [wifi, setWifi] = useState(wifiOnly)
  const [use, setUse] = useState(null)
  const [keep, setKeep] = useState(keepUpTo)
  const [cache, setCache] = useState(null) // bytes
  const [cleaning, setCleaning] = useState(null) // 'busy' | 'failed'
  const signedIn = !!sync.account
  const measure = () => Promise.all([storageUse().then(setUse), cacheUse(signedIn).then(setCache)]).catch((e) => console.error('storage size failed', e))
  const clean = async () => {
    if (!(await confirmDialog(t.cacheConfirm, { okLabel: t.cacheClear }))) return
    setCleaning('busy')
    const failed = await clearCache(signedIn).catch((e) => { console.warn('clearing the cache failed', e); return true })
    setCleaning(failed ? 'failed' : null)
    measure()
  }
  useEffect(() => { measure() }, [sync.lastSync, signedIn])
  const megabytes = (mb) => formatSize(mb * 1024 * 1024, lang)
  const changeKeep = async (mb) => {
    setKeepUpTo(mb)
    setKeep(mb)
    if (sync.account) await freeKeptDownloads().catch((e) => console.warn('freeing downloads failed', e)) // tried again after the next sync
    measure()
  }
  const fontStyle = (f) => ({ fontFamily: f === SYSTEM ? 'system-ui' : `'${f}'` })
  const fontName = (f) => (f === SYSTEM ? t.systemFont : f)
  useEscape(() => (choice ? setChoice(null) : onClose()))
  const fontOptions = (list, sample) => Object.keys(list).map((f) => ({ key: f, text: fontName(f), sample, style: fontStyle(f) }))
  const choices = {
    preview: { title: t.previewSize, options: PREVIEWS.map((p) => ({ key: p, text: t.previews[p] })), value: preview, onChange: setPreview },
    ar: { title: t.arabicFont, options: fontOptions(AR_FONTS, 'أبجد هوز'), value: fonts.ar, onChange: (ar) => setFonts({ ...fonts, ar }) },
    en: { title: t.englishFont, options: fontOptions(EN_FONTS, 'Aa Bb Cc'), value: fonts.en, onChange: (en) => setFonts({ ...fonts, en }) },
    keep: { title: t.keepUpTo, options: KEEP_SIZES.map((mb) => ({ key: mb, text: megabytes(mb) })), value: keep, onChange: changeKeep },
  }
  const syncState = sync.status === 'idle' ? `${t.sync.lastSync}: ${lastSyncText(sync.lastSync, t, lang)}` : [t.sync.states[sync.status], sync.status === 'error' && sync.error].filter(Boolean).join(' · ')
  const size = (bytes) => (use ? formatSize(bytes(use), lang) : '…')

  return (
    <div className="modal-backdrop page" onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div className="settings" role="dialog" aria-modal="true" aria-label={t.settings}>
        <header className="settings-bar">
          <button className="icon-btn back-icon" onClick={onClose} title={t.close} aria-label={t.close}><Icon name="back" /></button>
          <h2>{t.settings}</h2>
        </header>
        <div className="settings-scroll">
          <section>
            <h3>{t.sync.title}</h3>
            <div className="set-card">
              {sync.account ? (
                <>
                  <div className="set-row">
                    <span className="avatar">{(sync.account.name || sync.account.username || '?').trim()[0]}</span>
                    <span className="set-text"><span dir="auto">{sync.account.name}</span><small><bdi>{sync.account.username}</bdi></small></span>
                  </div>
                  <SettingsRow icon="refresh" title={t.sync.syncNow} onClick={sync.syncNow} disabled={sync.status === 'syncing'}
                    hint={[sync.upload ? `${t.sync.uploading} ${sync.upload.name} · ${sync.upload.pct}%` : syncState, sync.waiting && t.sync.waiting(sync.waiting)].filter(Boolean).join(' · ')} />
                  <label className="set-row switch-row">
                    <Icon name="wifi" />
                    <span className="set-text"><span>{t.sync.wifiOnly}</span><small>{t.sync.wifiOnlyHint}</small></span>
                    <input type="checkbox" role="switch" checked={wifi} onChange={(e) => {
                      localStorage.setItem('notati.wifiOnly', e.target.checked ? '1' : '0'); setWifi(e.target.checked)
                    }} />
                  </label>
                  <SettingsRow icon="signOut" title={t.sync.signOut} danger onClick={async () => { if (await confirmDialog(t.sync.signOutConfirm, { danger: true, icon: 'signOut', okLabel: t.sync.signOut })) sync.signOut() }} />
                </>
              ) : (
                <div className="set-block">
                  <p>{t.sync.intro}</p>
                  <button className="filled-btn" onClick={sync.signIn}><Icon name="microsoft" size={18} /> {t.sync.signIn}</button>
                  {sync.error && <p className="account-error">{sync.error}</p>}
                </div>
              )}
            </div>
          </section>

          <section>
            <h3>{t.appearance}</h3>
            <div className="set-card">
              <div className="set-block">
                <span>{t.theme}</span>
                <Segmented label={t.theme} value={theme} onChange={setTheme} options={[['light', t.lightMode, 'sun'], ['dark', t.darkMode, 'moon']]} />
            </div>
            <SettingsRow icon="paint" title={t.appTheme} hint={[t.themes[look.color], t.cornerNames[look.corners]].join(' · ')} onClick={() => setChoice('look')} aria-haspopup="dialog" />
            <SettingsRow icon="preview" title={t.previewSize} hint={t.previews[preview]} onClick={() => setChoice('preview')} aria-haspopup="dialog" />
            </div>
          </section>

          <section>
            <h3>{t.languageAndFonts}</h3>
            <div className="set-card">
              <div className="set-block">
                <span>{t.interfaceLang}</span>
                <Segmented label={t.interfaceLang} value={lang} onChange={setLang} options={[['ar', 'العربية'], ['en', 'English']]} />
            </div>
            <SettingsRow icon="textFormat" title={t.arabicFont} hint={fontName(fonts.ar)} onClick={() => setChoice('ar')} aria-haspopup="dialog" />
            <TextSize title={t.arabicSize} lang="ar" sample="هكذا تظهر ملاحظاتك" value={textSize.ar} onChange={(ar) => setTextSize({ ...textSize, ar })} t={t} />
            <SettingsRow icon="textFormat" title={t.englishFont} hint={fontName(fonts.en)} onClick={() => setChoice('en')} aria-haspopup="dialog" />
            <TextSize title={t.englishSize} lang="en" sample="Your notes look like this" value={textSize.en} onChange={(en) => setTextSize({ ...textSize, en })} t={t} />
            </div>
            <p className="set-note outside">{t.deviceSettings}</p>
          </section>

          <section>
            <h3>{t.storage}</h3>
            <div className="set-card">
              <SettingsRow icon="note" title={t.storageNotes(use?.notes ?? 0)} value={size((u) => u.noteBytes)} />
              <SettingsRow icon="attach" title={t.storageFiles(use?.files ?? 0)} value={size((u) => u.fileBytes)} />
              <SettingsRow icon="storage" title={t.storageTotal} value={size((u) => u.noteBytes + u.fileBytes)} />
              {isNative && (
                <SettingsRow icon="download" title={t.keepUpTo} hint={t.keepUpToHint(megabytes(keep))} onClick={() => setChoice('keep')} aria-haspopup="dialog" />
              )}
              <SettingsRow icon="clean" title={t.cache} hint={cleaning === 'failed' ? t.cacheFailed : t.cacheHint} value={cache === null ? '…' : formatSize(cache, lang)}>
                <button className="text-btn" onClick={clean} disabled={!cache || cleaning === 'busy'}>{cleaning === 'busy' ? t.cacheClearing : t.cacheClear}</button>
              </SettingsRow>
            </div>
          </section>

          <BackupSection t={t} lang={lang} onRestored={onRestored} />
        </div>
      </div>
      {choice === 'look' && <ThemeDialog look={look} setLook={setLook} dark={theme === 'dark'} t={t} onClose={() => setChoice(null)} />}
      {choices[choice] && <ChoiceDialog t={t} {...choices[choice]} onClose={() => setChoice(null)} />}
    </div>
  )
}
