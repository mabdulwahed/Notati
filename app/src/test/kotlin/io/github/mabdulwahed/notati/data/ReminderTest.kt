package io.github.mabdulwahed.notati.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class ReminderTest {
    private fun t(text: String) = LocalDateTime.parse(text)

    @Test fun `one that is not repeated rings once and is then over`() {
        val r = Reminder(t("2026-12-26T09:00"))
        assertEquals(r.at, r.ringAfter(t("2026-12-25T10:00")))
        assertNull(r.ringAfter(r.at))
        assertNull(r.done(t("2026-12-26T09:05")))
        val later = r.copy(later = t("2026-12-26T10:05"))
        assertEquals(t("2026-12-26T10:05"), later.ringAfter(t("2026-12-26T09:05")))
        assertEquals(t("2026-12-26T10:05"), later.due)
    }

    @Test fun `a repeated one goes on, seen to or not`() {
        val r = Reminder(t("2026-12-20T09:00"), Repeat.WEEKLY)
        assertEquals(t("2027-01-03T09:00"), r.ringAfter(t("2026-12-27T09:00")))
        assertEquals(t("2027-01-03T09:00"), r.done(t("2026-12-28T12:00"))!!.at)
        // Before its time, the one that is due is passed over.
        assertEquals(t("2026-12-27T09:00"), r.done(t("2026-12-19T12:00"))!!.at)
        val later = r.copy(later = t("2026-12-20T10:00"))
        assertEquals(t("2026-12-20T10:00"), later.ringAfter(t("2026-12-20T09:30")))
        assertNull(later.done(t("2026-12-20T10:01"))!!.later)
    }

    @Test fun `the end of the month comes back after a shorter one`() {
        val r = Reminder(t("2027-01-31T09:00"), Repeat.MONTHLY)
        val february = r.done(t("2027-01-31T09:01"))!!
        assertEquals(t("2027-02-28T09:00"), february.at)
        assertEquals(t("2027-03-31T09:00"), february.done(t("2027-02-28T09:01"))!!.at)
    }

    @Test fun `it is kept with its note, in OneDrive and backups too`() {
        for (r in listOf(Reminder(t("2026-12-26T09:00")), Reminder(t("2027-02-28T09:00"), Repeat.MONTHLY, 31, t("2027-02-28T10:00")))) {
            val note = Note("a").remind(r)
            assertEquals(r, Note.of(note.toJson()).reminder)
            assertEquals(false, note.isEmpty)
            assertNull(note.remind(null).reminder)
        }
        assertNull(Note.of(kotlinx.serialization.json.Json.parseToJsonElement("""{"id":"a","reminder":{"at":"soon"}}""") as kotlinx.serialization.json.JsonObject).reminder)
    }
}
