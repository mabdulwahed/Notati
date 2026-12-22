import { CARDS, CORNERS, FOLDER_THEMES } from '../meta.js'
import { useBack } from '../back.js'
import Segmented from './Segmented.jsx'

// The look of the app: colour, corners and cards. Each choice is applied at once.
export default function ThemeDialog({ look, setLook, dark, t, onClose }) {
  useBack(true, onClose)
  const names = (keys, texts) => keys.map((k) => [k, texts[k]])
  return (
    <div className="modal-backdrop center" onMouseDown={(e) => { e.stopPropagation(); if (e.target === e.currentTarget) onClose() }}>
      <div className="dialog look-dialog" role="dialog" aria-modal="true" aria-label={t.appTheme}>
        <h2>{t.appTheme}</h2>
        <div className="look-sample" aria-hidden="true">
          {['default', 'yellow'].map((color) => (
            <div key={color} className={`note-card note-${color}`}><h3>{t.sampleTitle}</h3><p>{t.sampleText}</p></div>
          ))}
        </div>
        <h3>{t.themeColor}</h3>
        <div className="theme-grid" role="radiogroup" aria-label={t.themeColor}>
          {Object.entries(FOLDER_THEMES).map(([key, th]) => {
            const on = look.color === key
            const colors = th && (dark ? [th.dark, th.darkAccent] : [th.light, th.accent])
            return (
              <button key={key} role="radio" aria-checked={on} className={on ? 'selected' : ''} onClick={() => setLook({ ...look, color: key })}>
                <span className={`theme-swatch ${th ? '' : 'teal'}`} style={colors ? { background: colors[0], borderColor: colors[1] } : undefined}>
                  <span style={colors ? { background: colors[1] } : undefined} />
                </span>
                {t.themes[key]}
              </button>
            )
          })}
        </div>
        <h3>{t.corners}</h3>
        <Segmented label={t.corners} options={names(CORNERS, t.cornerNames)} value={look.corners} onChange={(corners) => setLook({ ...look, corners })} />
        <h3>{t.cards}</h3>
        <Segmented label={t.cards} options={names(CARDS, t.cardNames)} value={look.cards} onChange={(cards) => setLook({ ...look, cards })} />
        <div className="dialog-foot"><button className="text-btn" onClick={onClose}>{t.done}</button></div>
      </div>
    </div>
  )
}
