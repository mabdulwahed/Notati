import { useEffect, useRef } from 'react'

// Open layers, oldest first. Android's back button closes the newest one.
const layers = []

// A change of `key` moves the layer to the top again.
export function useBack(active, onBack, key) {
  const ref = useRef(onBack)
  ref.current = onBack
  useEffect(() => {
    if (!active) return
    const layer = () => ref.current()
    layers.push(layer)
    return () => { layers.splice(layers.indexOf(layer), 1) }
  }, [active, key])
}

// Returns false when there is nothing left to close.
export function goBack() {
  const layer = layers.at(-1)
  if (!layer) return false
  document.activeElement?.blur() // commits a name being edited
  layer()
  return true
}
