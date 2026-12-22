// Link previews in OneDrive: one small file for each address, links/<hash>.json. A browser can't read other sites, so the web
// version shows what the phone found. They are kept out of the notes, where a preview found while a note is being edited
// on another device would look like a conflict.
import * as db from '../db.js'
import { noteLinks } from '../links.js'

const FILE = /^[0-9a-f]{64}\.json$/
const AT_ONCE = 6

async function pathOf(key) {
  const hash = await crypto.subtle.digest('SHA-256', new TextEncoder().encode(key))
  return `links/${[...new Uint8Array(hash)].map((b) => b.toString(16).padStart(2, '0')).join('')}.json`
}

async function inGroups(list, work) {
  for (let i = 0; i < list.length; i += AT_ONCE) await Promise.all(list.slice(i, i + AT_ONCE).map(work))
}

export async function usedLinks() {
  return new Set((await db.getAll('notes')).flatMap((n) => noteLinks(n).map((l) => l.key)))
}

// `items` are what changed in OneDrive. Returns whether anything new came in.
export async function pullPreviews(graph, items) {
  const here = new Map((await db.getAll('previews')).filter((p) => p._item).map((p) => [p._item, p]))
  for (const item of items) {
    // Removed by a device that no longer uses it. If a note here still does, it goes up again.
    if (item.deleted && here.has(item.id)) await db.put('previews', { ...here.get(item.id), _item: null })
  }
  const fresh = items.filter((i) => i.file && FILE.test(i.name) && !here.has(i.id))
  await inGroups(fresh, async (item) => {
    const data = await graph.readJson(item)
    if (typeof data?.key !== 'string') return
    const image = /^data:image\//.test(data.image) ? data.image : ''
    await db.put('previews', { key: data.key, title: String(data.title || ''), image, _item: item.id })
  })
  return fresh.length > 0
}

// Sends new previews and removes those that no note uses any more.
export async function pushPreviews(graph) {
  const used = await usedLinks()
  await inGroups(await db.getAll('previews'), async ({ _item, ...preview }) => {
    if (used.has(preview.key)) {
      if (!_item) await db.put('previews', { ...preview, _item: (await graph.writeJson(await pathOf(preview.key), preview)).id })
    } else {
      if (_item) await graph.remove(_item)
      await db.remove('previews', preview.key)
    }
  })
}
