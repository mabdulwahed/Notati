package io.github.mabdulwahed.notati.data

import kotlinx.serialization.json.*
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

enum class Repeat { DAILY, WEEKLY, MONTHLY }

/**
 * When a note is to be brought to mind, by the clock of wherever the phone is then. `day` is the day of the month that a monthly one goes
 * back to after a shorter month, and `later` a time it was put off to, which leaves the others of a repeated one as they are.
 */
data class Reminder(val at: LocalDateTime, val repeat: Repeat? = null, val day: Int = at.dayOfMonth, val later: LocalDateTime? = null) {
    val due: LocalDateTime get() = later ?: at

    private fun next(from: LocalDateTime) = when (repeat) {
        null -> null
        Repeat.DAILY -> from.plusDays(1)
        Repeat.WEEKLY -> from.plusWeeks(1)
        Repeat.MONTHLY -> from.plusMonths(1).let { it.withDayOfMonth(minOf(day, it.toLocalDate().lengthOfMonth())) }
    }
    private fun ownAfter(time: LocalDateTime) = generateSequence(at, ::next).firstOrNull { it > time }

    /** The first time it rings after this one. A repeated one also rings when the last was not seen to. */
    fun ringAfter(time: LocalDateTime): LocalDateTime? = listOfNotNull(later?.takeIf { it > time }, ownAfter(time)).minOrNull()

    /** What is left of it once it was seen to: the next time, or nothing. */
    fun done(now: LocalDateTime): Reminder? = if (repeat == null) null else copy(at = ownAfter(maxOf(now, at))!!, later = null)

    fun toJson() = buildJsonObject {
        put("at", at.toString())
        if (repeat != null) { put("repeat", repeat.name.lowercase()); put("day", day) }
        if (later != null) put("later", later.toString())
    }

    companion object {
        fun of(json: JsonObject): Reminder? = runCatching {
            fun time(key: String) = json.string(key)?.let(LocalDateTime::parse)
            val at = time("at")!!
            Reminder(at, json.string("repeat")?.let { name -> Repeat.entries.find { it.name.equals(name, true) } }, json["day"]?.jsonPrimitive?.intOrNull ?: at.dayOfMonth, time("later"))
        }.getOrNull()
    }
}

private const val KEY = "reminder"
val Note.reminder: Reminder? get() = (extra[KEY] as? JsonObject)?.let(Reminder::of)
fun Note.remind(reminder: Reminder?) = copy(extra = JsonObject(if (reminder == null) extra - KEY else extra + (KEY to reminder.toJson())))

/** The time now, as reminders are written. */
fun minuteNow(): LocalDateTime = LocalDateTime.now().truncatedTo(ChronoUnit.MINUTES)
