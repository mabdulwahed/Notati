import assert from 'node:assert/strict'
import { groupByDate, shortDate } from '../src/dates.js'

const t = { today: 'today', yesterday: 'yesterday', last7: 'last7', last30: 'last30' }
const now = new Date(2026, 11, 22, 0, 30) // half past midnight, so an hour ago was yesterday
const at = (...args) => ({ updatedAt: new Date(...args).toISOString() })
const notes = [at(2026, 11, 22, 0, 10), at(2026, 11, 21, 23, 50), at(2026, 11, 20), at(2026, 11, 15), at(2026, 11, 14), at(2026, 10, 22), at(2026, 10, 21), at(2026, 2, 1), at(2025, 11, 31), at(2025, 0, 1)]
const titles = (list) => groupByDate(list, 'updatedAt', t, 'en', now).map((g) => [g.title, g.notes.length])

assert.deepEqual(titles(notes), [['today', 1], ['yesterday', 1], ['last7', 2], ['last30', 2], ['November', 1], ['March', 1], ['2025', 2]])
assert.deepEqual(titles([...notes].reverse()).map(([name]) => name), ['2025', 'March', 'November', 'last30', 'last7', 'yesterday', 'today'])
assert.deepEqual(titles([at(2026, 11, 23)]), [['today', 1]]) // another device's clock can be ahead
assert.deepEqual(titles([]), [])

assert.match(shortDate(notes[0].updatedAt, 'en', now), /12:10/)
assert.equal(shortDate(notes[1].updatedAt, 'en', now), 'Monday')
assert.equal(shortDate(notes[3].updatedAt, 'en', now), '12/15/2026') // a week ago has the same day name as today
console.log('dates: ok')
