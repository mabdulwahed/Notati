// Choices for folder icons and label colours.
export const FOLDER_ICONS = [
  'folder', 'briefcase', 'home', 'star', 'heart', 'book', 'school', 'wallet',
  'plane', 'health', 'code', 'music', 'camera', 'cart', 'bulb', 'person', 'gift', 'car',
]

export const LABEL_COLORS = {
  gray: '#7d8582', red: '#e5484d', orange: '#ef7d22', yellow: '#d4a106', green: '#30a46c',
  teal: '#0B6E69', blue: '#3e7bfa', purple: '#8e4ec6', pink: '#d6409f', brown: '#a0714f',
}

export const folderIcon = (f) => f?.icon || 'folder'
export const labelColor = (l) => LABEL_COLORS[l?.color] || LABEL_COLORS.gray
