import { useEffect } from 'react'
import Icon from './Icon.jsx'
import { AR_FONTS, EN_FONTS } from '../meta.js'

// Loads every font option once so each choice can be shown in its own typeface.
function usePreviewFonts() {
  useEffect(() => {
    if (document.getElementById('notati-font-previews')) return
    const all = { ...AR_FONTS, ...EN_FONTS }
    const link = document.createElement('link')
    link.id = 'notati-font-previews'
    link.rel = 'stylesheet'
    link.href = 'https://fonts.googleapis.com/css2?' +
      Object.entries(all).map(([f, w]) => `family=${f.replace(/ /g, '+')}:wght@${w}`).join('&') + '&display=swap'
    document.head.append(link)
  }, [])
}

export default function SettingsDialog({ t, theme, setTheme, lang, setLang, fonts, setFonts, onClose }) {
  usePreviewFonts()
  const Option = ({ on, onClick, children, style }) => (
    <button className={`option ${on ? 'on' : ''}`} aria-pressed={on} onClick={onClick} style={style}>
      {children}{on && <Icon name="check" size={16} />}
    </button>
  )

  return (
    <div className="modal-backdrop" onMouseDown={(e) => e.target === e.currentTarget && onClose()}>
      <div className="dialog settings" role="dialog" aria-modal="true" aria-label={t.settings}>
        <h2>{t.settings}</h2>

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

        <h3>{t.arabicFont}</h3>
        <div className="font-list">
          {Object.keys(AR_FONTS).map((f) => (
            <Option key={f} on={fonts.ar === f} onClick={() => setFonts({ ...fonts, ar: f })} style={{ fontFamily: `'${f}'` }}>
              <span className="font-sample" dir="rtl">أبجد هوز</span><span className="font-name">{f}</span>
            </Option>
          ))}
        </div>

        <h3>{t.englishFont}</h3>
        <div className="font-list">
          {Object.keys(EN_FONTS).map((f) => (
            <Option key={f} on={fonts.en === f} onClick={() => setFonts({ ...fonts, en: f })} style={{ fontFamily: `'${f}'` }}>
              <span className="font-sample" dir="ltr">Aa Bb Cc</span><span className="font-name">{f}</span>
            </Option>
          ))}
        </div>

        <p className="font-preview" dir="auto">{t.fontPreview}</p>
        <div className="dialog-foot"><button className="text-btn" onClick={onClose}>{t.done}</button></div>
      </div>
    </div>
  )
}
