import { useState } from 'react'
import Icon from './Icon.jsx'
import Sheet from './Sheet.jsx'
import { openLink } from '../links.js'

function Content({ link, preview }) {
  const { hostname, pathname, search } = new URL(link.url)
  const host = hostname.replace(/^www\./, '')
  const path = (pathname + search).replace(/^\/$/, '')
  return (
    <>
      <span className="link-image">{preview?.image ? <img src={preview.image} alt="" draggable="false" /> : <Icon name="globe" size={26} />}</span>
      <span className="link-text">
        <span className="link-title" dir="auto">{preview?.title || host}</span>
        {(preview?.title || path) && <span className="link-host" dir="ltr">{preview?.title ? host : path}</span>}
      </span>
    </>
  )
}

// Along the bottom of a note in the list: its first link, and how many more there are. While notes are being selected,
// a tap selects the note as it does elsewhere on it.
export function LinkStrip({ links, previews, selecting }) {
  const [link] = links
  return (
    <button type="button" className="link-strip" onClick={(e) => { if (!selecting) { e.stopPropagation(); openLink(link.url) } }}>
      <Content link={link} preview={previews.get(link.key)} />
      <span className="link-end"><Icon name="openLink" size={18} />{links.length > 1 && <bdi dir="ltr">+{links.length - 1}</bdi>}</span>
    </button>
  )
}

// Under the text of an open note.
export function LinkCards({ links, previews, t, onHide }) {
  const [menu, setMenu] = useState(null) // the link whose menu is open
  const rows = menu && [
    { icon: 'openLink', label: t.openLink, onClick: () => openLink(menu.url) },
    { icon: 'copy', label: t.copyLink, onClick: () => navigator.clipboard.writeText(menu.url).catch((e) => console.warn('copy failed', e)) },
    ...(onHide ? [{ icon: 'close', label: t.hidePreview, onClick: () => onHide(menu.key) }] : []),
  ]
  return (
    <div className="link-cards">
      {links.map((l) => (
        <div key={l.key} className="link-card">
          <button type="button" className="link-main" onClick={() => openLink(l.url)}><Content link={l} preview={previews.get(l.key)} /></button>
          <button type="button" className="icon-btn" onClick={(e) => { e.stopPropagation(); document.activeElement?.blur(); setMenu(l) }}
            title={t.linkMenu} aria-label={t.linkMenu} aria-haspopup="dialog"><Icon name="more" /></button>
        </div>
      ))}
      {menu && <Sheet label={t.linkMenu} rows={rows} onClose={() => setMenu(null)} />}
    </div>
  )
}
