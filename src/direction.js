// Which way a text runs, from its first letter: 'rtl', 'ltr', or null when it has no letters yet.
const RTL = /[\u0590-\u08ff\ufb1d-\ufdff\ufe70-\ufefc]/
export function directionOf(text) {
  const letter = text.match(/\p{L}/u)?.[0]
  return letter ? (RTL.test(letter) ? 'rtl' : 'ltr') : null
}
