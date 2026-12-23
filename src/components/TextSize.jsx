import { useEffect, useRef, useState } from 'react'
import { TEXT_SIZE } from '../meta.js'

const { min, max, step, normal } = TEXT_SIZE

// A slider for the size of one language's text. The sample follows the finger, and the page changes once it is let go, because a
// page that grows would move the slider away from under it.
export default function TextSize({ title, sample, lang, value, onChange, t }) {
  const [size, setSize] = useState(value)
  const input = useRef()
  const save = useRef()
  save.current = onChange
  useEffect(() => setSize(value), [value])
  useEffect(() => {
    const el = input.current
    const letGo = () => save.current(Number(el.value)) // the browser's own event: React's onChange runs while dragging
    el.addEventListener('change', letGo)
    return () => el.removeEventListener('change', letGo)
  }, [])
  return (
    <div className="set-block text-size">
      <div className="size-head">
        <span>{title}</span>
        {value !== normal && <button className="text-btn" onClick={() => onChange(normal)}>{t.normalSize}</button>}
      </div>
      <div className="size-row">
        <input ref={input} type="range" className="slider" min={min} max={max} step={step} value={size} aria-label={title} aria-valuetext={`${size}%`}
          style={{ '--pos': `${((size - min) / (max - min)) * 100}%` }} onChange={(e) => setSize(Number(e.target.value))} />
        <output>{size}%</output>
      </div>
      <p className="size-sample" lang={lang} dir={lang === 'ar' ? 'rtl' : 'ltr'} style={{ fontSize: `${size * 0.16}px` }}>{sample}</p>
    </div>
  )
}
