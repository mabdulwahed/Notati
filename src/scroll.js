import { useEffect, useState } from 'react'

const STEP = 12 // a shaky finger is not a change of direction

// Whether the page was last scrolled down, away from its top.
export function useScrolledDown() {
  const [down, setDown] = useState(false)
  useEffect(() => {
    let last = scrollY
    const onScroll = () => {
      if (scrollY < 40) setDown(false)
      else if (Math.abs(scrollY - last) < STEP) return
      else setDown(scrollY > last)
      last = scrollY
    }
    addEventListener('scroll', onScroll, { passive: true })
    return () => removeEventListener('scroll', onScroll)
  }, [])
  return down
}
