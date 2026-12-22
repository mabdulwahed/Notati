import { COLORS } from '../i18n.js'
import Icon from './Icon.jsx'

export default function ColorPicker({ value, onChange, t }) {
  return (
    <div className="color-picker" role="radiogroup" aria-label={t.color} onClick={(e) => e.stopPropagation()}>
      {COLORS.map((c) => (
        <button key={c} role="radio" aria-checked={value === c} title={t.colors[c]} aria-label={t.colors[c]}
          className={`swatch note-${c} ${value === c ? 'selected' : ''}`} onClick={() => onChange(c)}>
          {value === c && <Icon name="check" size={16} />}
        </button>
      ))}
    </div>
  )
}
