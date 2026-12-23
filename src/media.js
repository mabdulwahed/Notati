import { useSyncExternalStore } from 'react'

// Whether there is room for the menu, the notes and an open note side by side. styles.css uses the same width.
const wide = matchMedia('(min-width: 1001px)')
const subscribe = (fn) => { wide.addEventListener('change', fn); return () => wide.removeEventListener('change', fn) }
export const useWide = () => useSyncExternalStore(subscribe, () => wide.matches)
