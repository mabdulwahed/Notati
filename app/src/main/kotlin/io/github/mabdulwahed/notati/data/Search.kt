package io.github.mabdulwahed.notati.data

import java.text.Normalizer

private val IGNORED = Regex("""[\p{M}\u0640\u200b-\u200f\u202a-\u202e\u2066-\u2069]""")

/**
 * Text as search compares it, the same as in the web version. Arabic is written in several ways for the same word, so these count as equal:
 * أ إ آ ٱ = ا, ة = ه, ى = ي, ؤ = و, ئ = ي, with or without tashkeel or tatweel, and ٣ = 3. Latin accents and case are ignored too.
 */
fun normalize(s: String): String {
    val plain = IGNORED.replace(Normalizer.normalize(s, Normalizer.Form.NFKD), "")
    return buildString(plain.length) {
        for (c in plain) append(when (c) {
            'ٱ' -> 'ا'; 'ة' -> 'ه'; 'ى', 'ی' -> 'ي'; 'ک' -> 'ك'
            in '٠'..'٩' -> '0' + (c - '٠'); in '۰'..'۹' -> '0' + (c - '۰')
            else -> c
        })
    }.lowercase()
}

fun searchWords(query: String) = normalize(query).split(Regex("\\s+")).filter { it.isNotEmpty() }

/** Where the words are in a text as it is written, in order, joined where they touch. */
fun findRanges(text: String, words: List<String>): List<IntRange> {
    if (words.isEmpty()) return emptyList()
    val plain = StringBuilder()
    val starts = ArrayList<Int>() // for each letter of the normalised text, where the letter it came from starts
    var at = 0
    while (at < text.length) {
        val size = Character.charCount(text.codePointAt(at))
        val n = normalize(text.substring(at, at + size))
        repeat(n.length) { starts += at }
        plain.append(n)
        at += size
    }
    starts += text.length
    val found = ArrayList<IntRange>()
    for (w in words) {
        var i = plain.indexOf(w)
        while (i >= 0) {
            val last = starts[i + w.length - 1]
            var end = i + w.length
            while (end < starts.lastIndex && starts[end] == last) end++ // a word that ends inside a joined letter, such as ﷲ, takes all of it
            found += starts[i]..<starts[end]
            i = plain.indexOf(w, i + w.length)
        }
    }
    return found.sortedBy { it.first }.fold(ArrayList()) { out, r ->
        val before = out.lastOrNull()
        if (before != null && r.first <= before.last + 1) out[out.lastIndex] = before.first..maxOf(before.last, r.last) else out += r
        out
    }
}
