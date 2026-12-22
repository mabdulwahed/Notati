// What the cards of links show. The phone reads the pages; the web version gets the results through OneDrive.
import { useCallback, useEffect, useRef, useState } from 'react'
import * as db from './db.js'
import { noteLinks } from './links.js'
import { isNative, pagePreview } from './native.js'
import { usedLinks } from './sync/previews.js'

const SETTLE = 3000 // an address may still be being typed

export const shownLinks = (note) => noteLinks(note).filter((l) => !note.hiddenLinks?.includes(l.key))

// Returns { previews, reloadPreviews }, where `previews` is a Map from a link's key to { title, image }.
export function usePreviews(notes, onFound) {
  const [previews, setPreviews] = useState(null)
  const tried = useRef(new Set()) // one that fails is tried again the next time the app starts
  const busy = useRef(false)
  const found = useRef(onFound)
  found.current = onFound

  const reloadPreviews = useCallback(async () => setPreviews(new Map((await db.getAll('previews')).map((p) => [p.key, p]))), [])
  useEffect(() => { reloadPreviews().catch((e) => console.error('previews failed', e)) }, [reloadPreviews])

  useEffect(() => {
    if (!isNative || !previews) return
    const timer = setTimeout(async () => {
      if (busy.current || !navigator.onLine) return
      const missing = new Map(notes.filter((n) => !n.trashed).sort((a, b) => b.updatedAt.localeCompare(a.updatedAt))
        .flatMap(shownLinks).filter((l) => !previews.has(l.key) && !tried.current.has(l.key)).map((l) => [l.key, l]))
      if (!missing.size) return
      busy.current = true
      let added = false
      for (const { key, url } of missing.values()) {
        tried.current.add(key)
        try {
          const preview = { key, ...await pagePreview(url), _item: null }
          if (!(await usedLinks()).has(key)) continue // changed or deleted meanwhile
          await db.put('previews', preview)
          setPreviews((all) => new Map(all).set(key, preview))
          added = true
        } catch (e) { console.warn('link preview failed', e) }
      }
      busy.current = false
      if (added) found.current()
      else setPreviews((all) => new Map(all)) // looks again for links added meanwhile
    }, SETTLE)
    return () => clearTimeout(timer)
  }, [notes, previews])

  return { previews: previews || EMPTY, reloadPreviews }
}
const EMPTY = new Map()
