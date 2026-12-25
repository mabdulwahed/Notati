package io.github.mabdulwahed.notati

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.edit
import io.github.mabdulwahed.notati.data.Note
import io.github.mabdulwahed.notati.data.contentsOf
import io.github.mabdulwahed.notati.data.reminder
import io.github.mabdulwahed.notati.data.remind
import io.github.mabdulwahed.notati.ui.inAppLanguage
import io.github.mabdulwahed.notati.ui.nameOf
import io.github.mabdulwahed.notati.ui.named
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Brings notes to mind. One alarm is set at a time, for the next that is to ring, and what should have rung since the last look rings then,
 * as after the phone was off. Called on the main thread, once the notes are loaded.
 */
class Reminders(private val app: App, private val now: () -> LocalDateTime = LocalDateTime::now) {
    private val prefs = app.getSharedPreferences("reminders", Context.MODE_PRIVATE)
    private val notifications = app.getSystemService(NotificationManager::class.java)
    private val alarms = app.getSystemService(AlarmManager::class.java)
    private fun waiting() = app.store.notes.mapNotNull { n -> if (n.trashed) null else n.reminder?.let { n to it } }

    /** To be called when notes, the time or the place on earth have changed. */
    fun plan() {
        if (!app.store.loaded) return
        val now = now()
        val last = prefs.getString("last", null)?.let(LocalDateTime::parse)?.takeIf { it <= now } ?: now
        val waiting = waiting()
        for ((note, reminder) in waiting) reminder.ringAfter(last)?.let { if (it <= now) show(note) }
        prefs.edit { putString("last", now.toString()) }
        // What was seen to in the app, or put off, has nothing more to say.
        val due = waiting.filter { (_, r) -> r.due <= now }.map { it.first.id }
        for (shown in notifications.activeNotifications) if (shown.id == ID && shown.tag !in due) notifications.cancel(shown.tag, ID)

        val alarm = PendingIntent.getBroadcast(app, 0, Intent(app, ReminderReceiver::class.java).setAction(RING), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val next = waiting.mapNotNull { it.second.ringAfter(now) }.minOrNull() ?: return alarms.cancel(alarm)
        val at = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        try { alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm) } catch (e: SecurityException) {
            Log.w("Reminders", "not to the minute", e)
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, alarm)
        }
    }

    fun done(id: String) = change(id) { it.remind(it.reminder?.done(now())) }
    fun later(id: String) = change(id) { note -> note.remind(note.reminder?.copy(later = now().withSecond(0).withNano(0).plusHours(1))) }
    private fun change(id: String, how: (Note) -> Note) {
        app.beforeNoteChanges(id)
        app.store.note(id)?.takeIf { it.reminder != null }?.let { app.store.save(how(it)) }
        notifications.cancel(id, ID)
        plan()
    }

    private fun show(note: Note) {
        val words = app.inAppLanguage(app.prefs.english)
        notifications.createNotificationChannel(NotificationChannel(CHANNEL, words.getString(R.string.reminders), NotificationManager.IMPORTANCE_HIGH))
        val hidden = app.lock.locked(app.store.folders)
        val locked = app.prefs.lockApp || note.folderId in hidden
        val text = if (locked) words.getString(R.string.locked_note_open) else contentsOf(words.named(app.store, note, hidden)).let { if (note.title.isBlank()) it.text else listOf(it.text, it.tasks.joinToString("، ") { t -> t.text }).firstOrNull { s -> s.isNotEmpty() }.orEmpty() }.take(300)
        fun press(action: String, code: Int) = PendingIntent.getBroadcast(app, code, Intent(app, ReminderReceiver::class.java).setAction(action).putExtra(Wish.NOTE, note.id).setIdentifier(note.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open = PendingIntent.getActivity(app, 2, Wish.intent(app, null).putExtra(Wish.NOTE, note.id).setIdentifier(note.id), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun action(name: Int, what: PendingIntent) = Notification.Action.Builder(null, words.getString(name), what).build()
        notifications.notify(note.id, ID, Notification.Builder(app, CHANNEL).setSmallIcon(R.drawable.ic_bell)
            .setContentTitle(if (locked) words.getString(R.string.reminder_locked) else words.nameOf(note)).setContentText(text)
            .setCategory(Notification.CATEGORY_REMINDER).setContentIntent(open).setAutoCancel(true).setColor(0xffdba000.toInt())
            .addAction(action(R.string.reminder_done, press(DONE, 1))).addAction(action(R.string.reminder_later, press(LATER, 1))).build())
    }

    companion object {
        const val CHANNEL = "reminders"
        const val ID = 2
        const val RING = "ring"
        const val DONE = "done"
        const val LATER = "later"
    }
}

/** Hears the alarm and the buttons of its notification. Also that the phone was started, or its clock changed, when Android drops alarms or they are off. */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as App
        val pending = goAsync()
        MainScope().launch {
            // The app may have been started just for this.
            withTimeoutOrNull(8000) { while (!app.store.loaded) delay(50) }
            if (app.store.loaded) {
                val id = intent.getStringExtra(Wish.NOTE)
                when {
                    id != null && intent.action == Reminders.DONE -> app.reminders.done(id)
                    id != null && intent.action == Reminders.LATER -> app.reminders.later(id)
                    else -> app.reminders.plan()
                }
                withTimeoutOrNull(5000) { app.store.written() }
                if (id != null) app.syncAway()
            }
            pending?.finish()
        }
    }
}
