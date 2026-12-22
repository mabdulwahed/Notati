import Icon from './Icon.jsx'

// One line of the settings page: an icon, what it is, and its current value or a hint. Pressing it is optional.
export default function SettingsRow({ icon, title, hint, value, danger, onClick, disabled, children, ...rest }) {
  const Tag = onClick ? 'button' : 'div'
  return (
    <Tag className={`set-row ${danger ? 'danger' : ''}`} onClick={onClick} disabled={onClick ? disabled : undefined} {...rest}>
      {icon && <Icon name={icon} />}
      <span className="set-text"><span>{title}</span>{hint && <small>{hint}</small>}</span>
      {value != null && <span className="set-value">{value}</span>}
      {children}
    </Tag>
  )
}
