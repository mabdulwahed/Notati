// Search rules. Run: node test/search.test.mjs
import assert from 'node:assert/strict'
import { normalize, searchWords, searchFields, matches, findRanges } from '../src/search.js'

const note = (title, text = '', attachments = []) => ({ title, text, attachments: attachments.map((name) => ({ name })) })
const finds = (query, n, names = { labels: [], folder: '' }) => matches(searchFields(n, names), searchWords(query))

for (const [query, title] of [
  ['احمد', 'أحمد'], ['أحمد', 'احمد'], ['الى', 'إلى'], ['الي', 'إلى'], ['مدرسه', 'المدرسة'], ['القران', 'القرآن'], ['مسوول', 'مسؤول'],
  ['محمد', 'مُحَمَّدٌ'], ['مُحمد', 'محمد'], ['سلام', 'ســـلام'], ['شاطي', 'شاطئ'], ['2026', 'فاتورة ٢٠٢٦'], ['٢٠٢٦', '2026'], ['cafe', 'Café'],
  ['ازمه', '\ufe83\ufeaf\ufee3\ufe94'], // joined letter forms, as copied from some PDFs
  ['سعر الليزر', 'الليزر الجديد وسعره'], // any order
]) assert.ok(finds(query, note(title)), `${query} should find ${title}`)

assert.ok(!finds('احمد سعيد', note('أحمد')), 'every word is needed')
assert.ok(!finds('كتاب', note('كاتب')))
assert.ok(finds('العمل احمد', note('أحمد'), { labels: ['العمل'], folder: '' }), 'words can be in different places')
assert.ok(finds('فاتوره', note('', '', ['فاتورة.pdf'])))
assert.equal(normalize(undefined), '')
const found = (query, text) => findRanges(text, searchWords(query)).map(([a, b]) => text.slice(a, b))
assert.deepEqual(found('احمد', 'كتب أحمد إلى أَحْمَدَ'), ['أحمد', 'أَحْمَدَ'], 'as written, with the marks on it')
assert.deepEqual(found('cafe 20', 'Café ٢٠٢٦'), ['Café', '٢٠'])
assert.deepEqual(found('سلام لام', 'ســـلام 👍 سلام'), ['ســـلام', 'سلام'], 'overlapping words give one mark')
assert.deepEqual(found('لا', 'نص ﻻ آخر'), ['ﻻ'])
assert.deepEqual(found('xyz', 'نص'), [])
console.log('search: all checks passed')

// Text shared from other apps.
const { textToHtml, splitLinks, noteLinks } = await import('../src/links.js')
assert.equal(textToHtml('أ & <b>\nhttps://x.com/a?b=1&c=2.'), '<p>أ &amp; &lt;b&gt;</p><p><a href="https://x.com/a?b=1&amp;c=2">https://x.com/a?b=1&amp;c=2</a>.</p>')
assert.equal(textToHtml('(https://x.com) https://en.wikipedia.org/wiki/A_(b)'), '<p>(<a href="https://x.com">https://x.com</a>) <a href="https://en.wikipedia.org/wiki/A_(b)">https://en.wikipedia.org/wiki/A_(b)</a></p>')
assert.deepEqual(splitLinks('انظر www.x.com، ثم http://localhost و https://'), [{ text: 'انظر ' }, { text: 'www.x.com', url: 'https://www.x.com' }, { text: '، ثم http://localhost و https://' }])
assert.deepEqual(splitLinks('لا رابط هنا'), [{ text: 'لا رابط هنا' }])
const linksIn = (title, body) => noteLinks({ title, body }).map((l) => l.url)
assert.deepEqual(linksIn('see www.a.com', '<p>x <a target="_blank" href="https://b.com/?a=1&amp;b=2">shown</a>, https://c.com/<strong>path</strong>.</p><p>https://d.com</p><p>end</p>'),
  ['https://www.a.com', 'https://b.com/?a=1&b=2', 'https://c.com/path', 'https://d.com'])
assert.deepEqual(linksIn('', '<p>http://a.com/x <a href="https://a.com/x#part">again</a> <a href="mailto:me@a.com">mail</a></p><pre><code>https://code.com</code></pre>'), ['http://a.com/x'], 'each page once, no code or mail')
assert.deepEqual(linksIn('', undefined), [])
console.log('links: all checks passed')

// Labels typed with # in a note.
const { typedLabel } = await import('../src/components/LabelTyping.js')
assert.deepEqual(['#', 'نص #سف', 'a\n#x1', 'a#b', '# ', '#a b', '#a#b'].map((s) => typedLabel(s)?.query), ['', 'سف', 'x1', undefined, undefined, undefined, undefined])
assert.equal(typedLabel('نص #سف').start, 3)
console.log('typed labels: all checks passed')
