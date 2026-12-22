import { labelColor } from '../meta.js'
import Icon from './Icon.jsx'

export default function LabelChip({ label, onRemove, removeLabel, onClick }) {
  return (
    <span className={`chip label-chip ${onClick ? 'clickable' : ''}`} dir="auto" style={{ '--lc': labelColor(label) }}
      onClick={onClick}>
      <span className="dot" />
      {label.name}
      {onRemove && (
        <button onClick={(e) => { e.stopPropagation(); onRemove() }} aria-label={removeLabel}><Icon name="close" size={12} /></button>
      )}
    </span>
  )
}
