import Icon from './Icon.jsx'

// Two or more choices side by side in one outline.
export default function Segmented({ label, options, value, onChange }) {
  return (
    <div className="segmented" role="radiogroup" aria-label={label}>
      {options.map(([key, text, icon]) => (
        <button key={key} role="radio" aria-checked={value === key} className={value === key ? 'on' : ''} onClick={() => onChange(key)}>
          {(value === key || icon) && <Icon name={value === key ? 'check' : icon} size={18} />} {text}
        </button>
      ))}
    </div>
  )
}
