// Search rules. Run: node test/search.test.mjs
import assert from 'node:assert/strict'
import { normalize, searchWords, searchFields, matches } from '../src/search.js'

const note = (title, text = '', attachments = []) => ({ title, text, attachments: attachments.map((name) => ({ name })) })
const finds = (query, n, scope = 'all', names = { labels: [], folder: '' }) => matches(searchFields(n, names), searchWords(query), scope)

for (const [query, title] of [
  ['احمد', 'أحمد'], ['أحمد', 'احمد'], ['الى', 'إلى'], ['الي', 'إلى'], ['مدرسه', 'المدرسة'], ['القران', 'القرآن'], ['مسوول', 'مسؤول'],
  ['محمد', 'مُحَمَّدٌ'], ['مُحمد', 'محمد'], ['سلام', 'ســـلام'], ['شاطي', 'شاطئ'], ['2026', 'فاتورة ٢٠٢٦'], ['٢٠٢٦', '2026'], ['cafe', 'Café'],
  ['ازمه', '\ufe83\ufeaf\ufee3\ufe94'], // joined letter forms, as copied from some PDFs
  ['سعر الليزر', 'الليزر الجديد وسعره'], // any order
]) assert.ok(finds(query, note(title)), `${query} should find ${title}`)

assert.ok(!finds('احمد سعيد', note('أحمد')), 'every word is needed')
assert.ok(!finds('كتاب', note('كاتب')))
assert.ok(finds('العمل احمد', note('أحمد'), 'all', { labels: ['العمل'], folder: '' }), 'words can be in different places')
assert.ok(!finds('العمل', note('أحمد'), 'text', { labels: ['العمل'], folder: '' }))
assert.ok(finds('فاتوره', note('', '', ['فاتورة.pdf']), 'attachment'))
assert.equal(normalize(undefined), '')
console.log('search: all checks passed')

// Text shared from other apps.
const { textToHtml, splitLinks } = await import('../src/links.js')
assert.equal(textToHtml('أ & <b>\nhttps://x.com/a?b=1&c=2.'), '<p>أ &amp; &lt;b&gt;</p><p><a href="https://x.com/a?b=1&amp;c=2">https://x.com/a?b=1&amp;c=2</a>.</p>')
assert.equal(textToHtml('(https://x.com) https://en.wikipedia.org/wiki/A_(b)'), '<p>(<a href="https://x.com">https://x.com</a>) <a href="https://en.wikipedia.org/wiki/A_(b)">https://en.wikipedia.org/wiki/A_(b)</a></p>')
assert.deepEqual(splitLinks('انظر www.x.com، ثم http://localhost و https://'), [{ text: 'انظر ' }, { text: 'www.x.com', url: 'https://www.x.com' }, { text: '، ثم http://localhost و https://' }])
assert.deepEqual(splitLinks('لا رابط هنا'), [{ text: 'لا رابط هنا' }])
console.log('links: all checks passed')
