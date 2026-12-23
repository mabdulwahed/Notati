import { COLORS } from '../i18n.js'
import Icon from './Icon.jsx'
import Sheet from './Sheet.jsx'

// The colour of a note, as the dot it gets in the list.
export default function ColorPicker({ value, onChange, onClose, t }) {
  return (
    <Sheet title={t.color} onClose={onClose}>
      <div className="color-grid" role="radiogroup" aria-label={t.color}>
        {COLORS.map((c) => (
          <button key={c} type="button" role="radio" aria-checked={value === c} className={value === c ? 'selected' : ''} onClick={() => { onClose(); onChange(c) }}>
            <span className={`swatch dot-${c}`}>{value === c && <Icon name="check" size={22} />}</span>
            {t.colors[c]}
          </button>
        ))}
      </div>
    </Sheet>
  )
}
