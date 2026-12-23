// The website has two apps at one address: the current one, and this one under /notebooks/. A browser keeps one storage for
// both, so the names of what is stored here start with this. The Android app has a storage of its own.
export const UNDER_SITE = '/notebooks/'
export const isUnderSite = !!globalThis.location?.pathname.includes(UNDER_SITE)
export const SPACE = isUnderSite ? 'notebooks' : 'notati'
