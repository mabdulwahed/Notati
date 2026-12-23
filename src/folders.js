// Folder tree helpers. A folder is { id, name, icon, theme, order, parentId } where parentId null = top level.

// As arranged by hand. Those that were never moved come after, by name.
const inOrder = (a, b) => (a.order ?? Infinity) - (b.order ?? Infinity) || a.name.localeCompare(b.name)

export function childrenMap(folders) {
  const ids = new Set(folders.map((f) => f.id))
  const map = new Map()
  for (const f of folders) {
    const parent = f.parentId && ids.has(f.parentId) ? f.parentId : null
    if (!map.has(parent)) map.set(parent, [])
    map.get(parent).push(f)
  }
  for (const list of map.values()) list.sort(inOrder)
  return map
}

// Depth-first list of { folder, depth, hasChildren }, skipping the children of collapsed folders.
export function flattenTree(folders, collapsed = new Set()) {
  const kids = childrenMap(folders)
  const out = []
  const walk = (parent, depth) => {
    for (const f of kids.get(parent) || []) {
      const hasChildren = (kids.get(f.id) || []).length > 0
      out.push({ folder: f, depth, hasChildren })
      if (!collapsed.has(f.id)) walk(f.id, depth + 1)
    }
  }
  walk(null, 0)
  return out
}

export function ancestors(folder, byId) {
  const out = []
  const seen = new Set()
  let p = folder && byId[folder.parentId]
  while (p && !seen.has(p.id)) { out.unshift(p); seen.add(p.id); p = byId[p.parentId] }
  return out
}

export const folderPath = (folder, byId) => [...ancestors(folder, byId), folder].map((f) => f.name).join(' › ')
