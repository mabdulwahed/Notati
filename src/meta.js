import { isNative } from './native.js'

// Choices for folder icons and label colours.
export const FOLDER_ICONS = [
  'folder', 'briefcase', 'home', 'star', 'heart', 'book', 'school', 'wallet',
  'plane', 'health', 'code', 'music', 'camera', 'cart', 'bulb', 'person', 'gift', 'car',
]

export const LABEL_COLORS = {
  gray: '#7d8582', red: '#e5484d', orange: '#d9660f', yellow: '#a67c00', green: '#30a46c',
  teal: '#0f8f88', blue: '#3e7bfa', purple: '#8e4ec6', pink: '#d6409f', brown: '#a0714f',
}

export const folderIcon = (f) => f?.icon || 'folder'
export const labelColor = (l) => LABEL_COLORS[l?.color] || LABEL_COLORS.gray

// Folder themes: an accent and a page tint, applied while the folder is open.
export const FOLDER_THEMES = {
  default: null,
  ocean: { accent: '#175d97', light: '#eef4fa', dark: '#111a23', darkAccent: '#6fb0ea' },
  forest: { accent: '#25683f', light: '#eef5ef', dark: '#121b15', darkAccent: '#6cc592' },
  sunset: { accent: '#a04312', light: '#fbf1ea', dark: '#1f1611', darkAccent: '#f29a66' },
  lavender: { accent: '#6243b0', light: '#f3f0fa', dark: '#18151f', darkAccent: '#b29cf0' },
  rose: { accent: '#a32c54', light: '#fbeef3', dark: '#1f1318', darkAccent: '#f08cae' },
  sand: { accent: '#74552a', light: '#f6f0e5', dark: '#1c1813', darkAccent: '#d9b27a' },
  graphite: { accent: '#4b5563', light: '#eef0f2', dark: '#15171a', darkAccent: '#a7b0bd' },
}
export const folderTheme = (f) => (f?.theme && FOLDER_THEMES[f.theme]) || null

// The look of the whole app on this device: a colour from the themes above, how round things are, and how cards are drawn.
export const CORNERS = ['round', 'soft', 'square']
export const CARDS = ['filled', 'outlined', 'raised']
const DEFAULT_LOOK = { color: 'default', corners: 'round', cards: 'filled' }

export function loadLook() {
  const saved = { ...DEFAULT_LOOK, ...JSON.parse(localStorage.getItem('notati.look') || '{}') }
  return {
    color: saved.color in FOLDER_THEMES ? saved.color : DEFAULT_LOOK.color,
    corners: CORNERS.includes(saved.corners) ? saved.corners : DEFAULT_LOOK.corners,
    cards: CARDS.includes(saved.cards) ? saved.cards : DEFAULT_LOOK.cards,
  }
}

// The colours a theme sets, for the page or for one folder. The rest are mixed from them in the styles.
export function themeColors(th, dark) {
  if (!th) return {}
  const [accent, bg] = dark ? [th.darkAccent, th.dark] : [th.accent, th.light]
  return { '--accent': accent, '--bg': bg, '--accent-soft': `color-mix(in srgb, ${accent} ${dark ? 24 : 12}%, ${bg})`, '--on-accent': dark ? th.dark : '#ffffff' }
}

export function applyLook(look, dark) {
  const root = document.documentElement
  const colors = themeColors(FOLDER_THEMES[look.color], dark)
  for (const name of ['--accent', '--bg', '--accent-soft', '--on-accent']) {
    if (colors[name]) root.style.setProperty(name, colors[name])
    else root.style.removeProperty(name)
  }
  root.classList.toggle('themed', !!FOLDER_THEMES[look.color])
  root.dataset.corners = look.corners
  root.dataset.cards = look.cards
}

// Fonts from Google Fonts, plus the phone's own font in the Android app. Text uses the English font first, so Arabic letters fall through to the Arabic font.
export const SYSTEM = 'system'
const systemFont = isNative ? { [SYSTEM]: null } : {}
export const AR_FONTS = {
  ...systemFont,
  'IBM Plex Sans Arabic': '400;500;600;700',
  'Noto Naskh Arabic': '400;500;600;700',
  'Noto Kufi Arabic': '400;500;600;700',
  'Cairo': '400;500;600;700',
  'Tajawal': '400;500;700',
  'Almarai': '400;700',
  'Readex Pro': '400;500;600;700',
  'Amiri': '400;700',
}
export const EN_FONTS = {
  ...systemFont,
  'IBM Plex Sans': '400;500;600;700',
  'Inter': '400;500;600;700',
  'Roboto': '400;500;700',
  'Lato': '400;700',
  'Nunito': '400;500;600;700',
  'Merriweather': '400;700',
  'Source Serif 4': '400;600;700',
}
const PLEX = { ar: 'IBM Plex Sans Arabic', en: 'IBM Plex Sans' }
const DEFAULT_FONTS = isNative ? { ar: SYSTEM, en: SYSTEM } : PLEX

export function loadFonts() {
  const saved = JSON.parse(localStorage.getItem('notati.fonts') || '{}')
  // The first Android builds saved Plex on their own: move those to the phone's font, once.
  if (isNative && !localStorage.getItem('notati.systemFont')) {
    localStorage.setItem('notati.systemFont', '1')
    if (saved.ar === PLEX.ar && saved.en === PLEX.en) return DEFAULT_FONTS
  }
  return { ...DEFAULT_FONTS, ...saved }
}

export function applyFonts(ar, en) {
  const families = [[ar, AR_FONTS[ar]], [en, EN_FONTS[en]]].filter(([, w]) => w)
  const href = 'https://fonts.googleapis.com/css2?' +
    families.map(([f, w]) => `family=${f.replace(/ /g, '+')}:wght@${w}`).join('&') + '&display=swap'
  let link = document.getElementById('notati-fonts')
  if (!link) {
    link = document.createElement('link')
    link.id = 'notati-fonts'
    link.rel = 'stylesheet'
    document.head.append(link)
  }
  if (!families.length) link.remove()
  else if (link.href !== href) link.href = href
  document.documentElement.style.setProperty('--font', [en, ar].map((f) => (f === SYSTEM ? 'system-ui' : `'${f}'`)).join(', ') + ', system-ui, sans-serif')
}

// Version 0.2.0 moved everyone to its list of rows with short previews. Go back to the usual view, once.
export function leaveRows() {
  if (!localStorage.getItem('notati.rows')) return
  localStorage.removeItem('notati.rows')
  localStorage.setItem('notati.layout', 'grid')
  if (localStorage.getItem('notati.preview') === 'short') localStorage.setItem('notati.preview', 'medium')
}

export const PREVIEWS = ['title', 'short', 'medium', 'full']
export const SORTS = ['updated', 'createdNew', 'createdOld', 'title']
export const sorters = {
  updated: (a, b) => b.updatedAt.localeCompare(a.updatedAt),
  createdNew: (a, b) => b.createdAt.localeCompare(a.createdAt),
  createdOld: (a, b) => a.createdAt.localeCompare(b.createdAt),
  title: (a, b) => (a.title || a.text).localeCompare(b.title || b.text),
}
