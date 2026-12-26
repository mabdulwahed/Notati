package io.github.mabdulwahed.notati.desktop

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import org.w3c.dom.Element
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory

/** The words of the app in one language: those of the Android app by the same names, and over them those that are said otherwise on a computer. */
class Tongue private constructor(val english: Boolean) {
    val rtl = !english
    private val locale: Locale = if (english) Locale.ENGLISH else Locale.forLanguageTag("ar-u-nu-latn")
    private val words = HashMap<String, String>()
    private val counted = HashMap<String, Map<String, String>>()

    init {
        // What needs no translation is only in the Arabic file.
        for (file in listOf("ar", "desktop-ar") + if (english) listOf("en", "desktop-en") else emptyList()) read(file)
    }

    private fun read(file: String) {
        val root = Tongue::class.java.getResourceAsStream("/words/$file.xml")!!.use { DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it).documentElement }
        for (i in 0 until root.childNodes.length) {
            val one = root.childNodes.item(i) as? Element ?: continue
            val name = one.getAttribute("name")
            when (one.tagName) {
                "string" -> words[name] = plain(one.textContent)
                "plurals" -> counted[name] = one.getElementsByTagName("item").let { items -> (0 until items.length).associate { k -> (items.item(k) as Element).let { it.getAttribute("quantity") to plain(it.textContent) } } }
            }
        }
    }
    /** As Android reads them. */
    private fun plain(text: String) = text.trim().replace(Regex("\\s+"), " ").replace(Regex("""\\(u([0-9a-fA-F]{4})|.)""")) { m ->
        if (m.groupValues[2].isNotEmpty()) m.groupValues[2].toInt(16).toChar().toString() else when (val c = m.groupValues[1]) { "n" -> "\n"; "t" -> "\t"; else -> c }
    }

    fun has(name: String) = name in words || name in counted
    fun say(name: String, vararg with: Any): String = words.getValue(name).let { if (with.isEmpty()) it else it.format(Locale.ENGLISH, *with) }

    /** A number of things, in the form that the language has for it. */
    fun count(name: String, n: Int): String {
        val forms = counted.getValue(name)
        val form = if (english) { if (n == 1) "one" else "other" } else when { n == 0 -> "zero"; n == 1 -> "one"; n == 2 -> "two"; n % 100 in 3..10 -> "few"; n % 100 in 11..99 -> "many"; else -> "other" }
        return (forms[form] ?: forms.getValue("other")).format(Locale.ENGLISH, "$n")
    }

    /** The time today, the day this week, and the date before that. `short` is for a list. */
    fun date(iso: String, short: Boolean, today: LocalDate = LocalDate.now()): String {
        val at = runCatching { Instant.parse(iso) }.getOrNull()?.atZone(ZoneId.systemDefault()) ?: return ""
        val day = at.toLocalDate()
        fun form(pattern: String) = at.format(DateTimeFormatter.ofPattern(pattern, locale))
        val time = form("h:mm a")
        return when (day) {
            today -> if (short) time else say("today", time)
            today.minusDays(1) -> if (short) say("yesterday_short") else say("yesterday", time)
            else -> if (short && day.isAfter(today.minusDays(7)) && day.isBefore(today)) form("EEEE")
            else form(if (at.year == today.year) "d MMMM" else "d MMMM yyyy").let { if (short) it else say("date_time", it, time) }
        }
    }

    fun day(at: LocalDate = LocalDate.now()): String = at.format(DateTimeFormatter.ofPattern("d MMMM yyyy", locale))

    companion object {
        private val arabic by lazy { Tongue(false) }
        private val latin by lazy { Tongue(true) }
        fun of(english: Boolean) = if (english) latin else arabic
    }
}

val LocalTongue = staticCompositionLocalOf<Tongue> { error("no language") }

@Composable
fun t(name: String, vararg with: Any) = LocalTongue.current.say(name, *with)
