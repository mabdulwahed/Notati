package io.github.mabdulwahed.notati.ui

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.data.*
import kotlinx.coroutines.delay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale

private fun Context.words(): Locale = Locale.forLanguageTag(if (resources.getBoolean(R.bool.rtl)) "ar-u-nu-latn" else "en")
private fun Context.hour(time: LocalTime) = time.format(DateTimeFormatter.ofPattern("h:mm a", words()))

/** "غداً 9:00 ص", or the day and its date when it is further away. */
fun reminderText(context: Context, at: LocalDateTime, today: LocalDate = LocalDate.now()): String {
    val day = at.toLocalDate()
    val name = when (day) {
        today -> context.getString(R.string.day_today)
        today.plusDays(1) -> context.getString(R.string.day_tomorrow)
        today.minusDays(1) -> context.getString(R.string.yesterday_short)
        else -> day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "EEEE d MMMM" else "d MMMM yyyy", context.words()))
    }
    return "$name ${context.hour(at.toLocalTime())}"
}

/** The time, for what changes with it. */
@Composable
fun rememberNow(): LocalDateTime = produceState(LocalDateTime.now()) { while (true) { delay(60_000L - System.currentTimeMillis() % 60_000); value = LocalDateTime.now() } }.value

@Composable
fun ReminderChip(reminder: Reminder) {
    val c = LocalColors.current
    val missed = reminder.due <= rememberNow()
    Chip(if (reminder.repeat != null) R.drawable.ic_repeat else R.drawable.ic_bell, reminderText(LocalContext.current, reminder.due), if (missed) c.red else c.accent, if (missed) c.redSoft else c.soft)
}

private fun nameOf(repeat: Repeat?) = when (repeat) { null -> R.string.repeat_none; Repeat.DAILY -> R.string.repeat_daily; Repeat.WEEKLY -> R.string.repeat_weekly; Repeat.MONTHLY -> R.string.repeat_monthly }

fun AppState.remind(id: String, reminder: Reminder?) { current(id)?.let { keep(it.remind(reminder)) } }

/** A reminder that was seen to goes, or to its next time. */
fun AppState.finish(note: Note) {
    val old = note.reminder ?: return
    val next = old.done(LocalDateTime.now())
    remind(note.id, next)
    say(if (next == null) context.getString(R.string.reminder_over) else context.getString(R.string.reminder_next, reminderText(context, next.at)), R.drawable.ic_bell) { remind(note.id, old) }
}

private enum class When { MENU, REPEAT, DAY, TIME }

/** When to be reminded: a few times at one press, or any day and time. `now` is what is set, and null set takes it away. */
@Composable
fun ReminderSheet(now: Reminder?, onClose: () -> Unit, onDone: () -> Unit, onSet: (Reminder?) -> Unit) {
    val c = LocalColors.current
    val context = LocalContext.current
    val clock = rememberNow()
    val today = clock.toLocalDate()
    var step by remember { mutableStateOf(When.MENU) }
    var back by remember { mutableStateOf(When.MENU) }
    var repeat by remember { mutableStateOf(now?.repeat) }
    var day by remember { mutableStateOf(now?.due?.takeIf { it > clock }?.toLocalDate() ?: today.plusDays(1)) }
    var time by remember { mutableStateOf(now?.at?.toLocalTime() ?: LocalTime.of(9, 0)) }
    fun set(at: LocalDateTime) { onSet(Reminder(at, repeat)); onClose() }
    val line = @Composable { HorizontalDivider(Modifier.padding(start = 52.dp), color = c.line) }
    @Composable
    fun Choice(icon: Int, name: Int, value: String?, leads: Boolean = false, tint: Color = c.accent, onClick: () -> Unit) = MenuRow(icon, stringResource(name), tint, value, leads, onClick)

    Sheet(stringResource(when (step) { When.MENU -> R.string.reminder; When.REPEAT -> R.string.repeat; When.DAY -> R.string.day_and_time; When.TIME -> R.string.time }), onClose) {
        BackHandler(step != When.MENU) { step = when (step) { When.TIME -> When.DAY; When.REPEAT -> back; else -> When.MENU } }
        Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
            when (step) {
                When.MENU -> {
                    if (now != null) {
                        val missed = now.due <= clock
                        CardColumn { Choice(if (missed) R.drawable.ic_circle_check else R.drawable.ic_bell, if (missed) R.string.reminder_done else R.string.reminder_set, reminderText(context, now.due), tint = if (missed) c.red else c.accent) { if (missed) onDone() else { back = When.MENU; step = When.DAY }; if (missed) onClose() } }
                        Spacer(Modifier.height(12.dp))
                    }
                    CardColumn {
                        val evening = today.atTime(20, 0)
                        val morning = today.plusDays(1).atTime(9, 0)
                        // The week starts on Sunday. When that is tomorrow, the one after is meant.
                        val week = today.plusDays(2).with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)).atTime(9, 0)
                        if (clock < evening.minusMinutes(15)) { Choice(R.drawable.ic_sunset, R.string.this_evening, context.hour(evening.toLocalTime())) { set(evening) }; line() }
                        val dayName = DateTimeFormatter.ofPattern("EEEE", context.words())
                        Choice(R.drawable.ic_sunrise, R.string.tomorrow_morning, "${morning.format(dayName)} ${context.hour(morning.toLocalTime())}") { set(morning) }
                        line()
                        Choice(R.drawable.ic_calendar_days, R.string.next_week, "${week.format(dayName)} ${context.hour(week.toLocalTime())}") { set(week) }
                        line()
                        Choice(R.drawable.ic_calendar_clock, R.string.other_time, null, true) { step = When.DAY }
                    }
                    Spacer(Modifier.height(12.dp))
                    CardColumn {
                        Choice(R.drawable.ic_repeat, R.string.repeat, stringResource(nameOf(repeat)), true) { back = When.MENU; step = When.REPEAT }
                        if (now != null) { line(); Choice(R.drawable.ic_bell_off, R.string.reminder_delete, null, tint = c.red) { onSet(null); onClose() } }
                    }
                }
                When.REPEAT -> CardColumn {
                    for (to in listOf(null) + Repeat.entries) {
                        if (to != null) HorizontalDivider(Modifier.padding(start = 16.dp), color = c.line)
                        PickRow(null, stringResource(nameOf(to)), to == repeat) {
                            repeat = to
                            // One that is set already takes it at once.
                            if (now != null && back == When.MENU) onSet(now.copy(repeat = to, day = now.at.dayOfMonth))
                            step = back
                        }
                    }
                }
                When.DAY -> {
                    CardColumn { Days(day, today) { day = it } }
                    Spacer(Modifier.height(12.dp))
                    CardColumn {
                        Choice(R.drawable.ic_clock, R.string.time, context.hour(time), true) { step = When.TIME }
                        line()
                        Choice(R.drawable.ic_repeat, R.string.repeat, stringResource(nameOf(repeat)), true) { back = When.DAY; step = When.REPEAT }
                    }
                    val at = day.atTime(time)
                    if (at <= clock) Text(stringResource(R.string.time_is_past), Modifier.padding(8.dp, 12.dp, 8.dp, 0.dp), c.red, fontSize = 15.sp)
                    Button({ set(at) }, Modifier.padding(top = 14.dp).fillMaxWidth().height(48.dp), at > clock, colors = ButtonDefaults.buttonColors(c.fill, c.onFill)) { Text(stringResource(R.string.save), fontSize = 17.sp) }
                }
                When.TIME -> {
                    val picked = rememberTimePickerState(time.hour, time.minute, false)
                    // It writes its digits as the phone does, and here has to do as the other times in the app.
                    val phone = remember { Locale.getDefault().also { Locale.setDefault(context.words()) } }
                    DisposableEffect(phone) { onDispose { Locale.setDefault(phone) } }
                    TimePicker(picked, Modifier.align(Alignment.CenterHorizontally), TimePickerDefaults.colors(
                        clockDialColor = c.card, selectorColor = c.fill, clockDialSelectedContentColor = c.onFill, clockDialContentColor = c.text, periodSelectorBorderColor = c.line,
                        periodSelectorSelectedContainerColor = c.fill, periodSelectorSelectedContentColor = c.onFill, periodSelectorContainerColor = c.card, periodSelectorContentColor = c.text,
                        timeSelectorSelectedContainerColor = c.soft, timeSelectorSelectedContentColor = c.accent, timeSelectorContainerColor = c.card, timeSelectorContentColor = c.text,
                    ))
                    Button({ time = LocalTime.of(picked.hour, picked.minute); step = When.DAY }, Modifier.fillMaxWidth().height(48.dp), colors = ButtonDefaults.buttonColors(c.fill, c.onFill)) { Text(stringResource(R.string.choose), fontSize = 17.sp) }
                }
            }
        }
    }
}

/** A month, from Sunday to Saturday. Days that are past can't be chosen. */
@Composable
private fun Days(chosen: LocalDate, today: LocalDate, onChoose: (LocalDate) -> Unit) = Column(Modifier.padding(10.dp, 8.dp)) {
    val c = LocalColors.current
    val context = LocalContext.current
    var month by remember { mutableStateOf(YearMonth.from(chosen)) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val first = month <= YearMonth.from(today)
        GlyphButton(backwards(), stringResource(R.string.month_before), enabled = !first, tint = if (first) c.muted.copy(alpha = .4f) else c.accent) { month = month.minusMonths(1) }
        Text(month.format(DateTimeFormatter.ofPattern("MMMM yyyy", context.words())), Modifier.weight(1f), c.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        GlyphButton(onwards(), stringResource(R.string.month_after)) { month = month.plusMonths(1) }
    }
    Row(Modifier.fillMaxWidth()) { for (name in stringArrayResource(R.array.week_days)) Text(name, Modifier.weight(1f).padding(vertical = 4.dp), c.muted, fontSize = 13.sp, textAlign = TextAlign.Center) }
    val empty = month.atDay(1).dayOfWeek.value % 7
    // All months are as high as the longest, so that nothing moves under the finger.
    for (week in 0..5) Row(Modifier.fillMaxWidth()) {
        for (place in 0..6) {
            val n = week * 7 + place - empty + 1
            if (n !in 1..month.lengthOfMonth()) { Spacer(Modifier.weight(1f).height(44.dp)); continue }
            val day = month.atDay(n)
            val on = day == chosen
            val name = day.format(DateTimeFormatter.ofPattern("EEEE d MMMM", context.words()))
            Box(Modifier.weight(1f).height(44.dp).clip(CircleShape).selectable(on, day >= today, Role.RadioButton) { onChoose(day) }.semantics { contentDescription = name }, Alignment.Center) {
                if (on) Box(Modifier.size(40.dp).background(c.fill, CircleShape))
                Text("$n", color = if (on) c.onFill else if (day < today) c.muted.copy(alpha = .5f) else if (day == today) c.accent else c.text, fontSize = 16.sp, fontWeight = if (on || day == today) FontWeight.SemiBold else null)
            }
        }
    }
}

fun Context.notificationsOn() = getSystemService(NotificationManager::class.java).run { areNotificationsEnabled() && getNotificationChannel(io.github.mabdulwahed.notati.Reminders.CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE }
fun Context.notificationSettings() = start(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))

private val isSamsung get() = Build.MANUFACTURER.equals("samsung", true)

/** Samsung silences an app that was not opened for a while, unless it is on this list. */
private fun Context.neverSleeping() = try {
    startActivity(Intent("com.samsung.android.sm.ACTION_OPEN_CHECKABLE_LISTACTIVITY").setPackage("com.samsung.android.lool").putExtra("activity_type", 2))
} catch (e: Exception) { start(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null))) }

/** What the first reminder needs from the phone. Returns what to call once one is set. */
@Composable
fun rememberReminderHelp(app: AppState): () -> Unit {
    val context = LocalContext.current
    var sleep by remember { mutableStateOf(false) }
    fun next() { if (isSamsung && !app.prefs.toldOfSleep) sleep = true }
    val ask = rememberLauncherForActivityResult(RequestPermission()) { allowed ->
        if (allowed) next() else context.toast(R.string.notifications_denied)
    }
    if (sleep) AlertDialog(
        { sleep = false; app.prefs.tellOfSleep() }, { TextButton({ sleep = false; app.prefs.tellOfSleep(); context.neverSleeping() }) { AsOnPage { Text(stringResource(R.string.open_settings), fontSize = 16.sp) } } },
        dismissButton = { TextButton({ sleep = false; app.prefs.tellOfSleep() }) { AsOnPage { Text(stringResource(R.string.not_now), fontSize = 16.sp) } } },
        title = { AsOnPage { Text(stringResource(R.string.sleep_title), fontSize = 19.sp) } }, text = { AsOnPage { Text(stringResource(R.string.sleep_text), fontSize = 16.sp, lineHeight = 25.sp) } },
    )
    return { if (context.notificationsOn()) next() else ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
}

/** The notes with reminders that may be seen now, the first due first. */
fun AppState.reminded(): List<Pair<Note, Reminder>> = notes.mapNotNull { n -> if (n.trashed) null else n.reminder?.let { n to it } }.sortedBy { it.second.due }

@Composable
fun RemindersScreen(app: AppState) {
    val c = LocalColors.current
    val context = LocalContext.current
    val now = rememberNow()
    val today = now.toLocalDate()
    val all = remember(app.store.notes, app.hidden) { app.reminded() }
    val (missed, coming) = all.partition { it.second.due <= now }
    val (soon, others) = coming.partition { it.second.due.toLocalDate() == today }
    var allowed by remember { mutableStateOf(context.notificationsOn()) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { allowed = context.notificationsOn() }
    Box(Modifier.fillMaxSize().background(c.page).statusBarsPadding()) {
        Column {
            Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) { BackButton(stringResource(R.string.app_title)) { app.back(Screen.Reminders) } }
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(18.dp, 0.dp, 18.dp, 112.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Text(stringResource(R.string.reminders), Modifier.padding(vertical = 4.dp).semantics { heading() }, c.text, fontSize = 26.sp, fontWeight = FontWeight.Bold) }
                if (!allowed && all.isNotEmpty()) item {
                    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.redSoft).clickable { context.notificationSettings() }.padding(16.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Glyph(R.drawable.ic_bell_off, null, c.red)
                        Text(stringResource(R.string.notifications_off), Modifier.weight(1f), c.text, fontSize = 16.sp, lineHeight = 24.sp)
                    }
                }
                for ((title, list) in listOf(R.string.reminders_missed to missed, R.string.day_today to soon, R.string.reminders_coming to others)) if (list.isNotEmpty()) {
                    item(key = title) { GroupTitle(stringResource(title)) }
                    items(list, { it.first.id }) { (note, reminder) -> ReminderRow(app, note, reminder, title) }
                }
                if (all.isEmpty()) item { Text(stringResource(R.string.reminders_none), Modifier.fillMaxWidth().padding(24.dp, 96.dp), c.muted, fontSize = 17.sp, lineHeight = 26.sp, textAlign = TextAlign.Center) }
            }
        }
        NewNoteButton(Modifier.align(Alignment.BottomEnd)) { app.newNote(null) }
    }
}

@Composable
private fun ReminderRow(app: AppState, note: Note, reminder: Reminder, group: Int) {
    val missed = group == R.string.reminders_missed
    val c = LocalColors.current
    val context = LocalContext.current
    val name = app.context.nameOf(note)
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(c.noteCard).border(1.dp, c.noteEdge, RoundedCornerShape(18.dp)).clickable { app.open(Screen.Editor(note.id)) }.heightIn(min = 68.dp).padding(start = 16.dp, end = 6.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        Glyph(R.drawable.ic_bell, null, if (missed) c.red else c.accent, 22.dp)
        Column(Modifier.weight(1f).padding(vertical = 10.dp), Arrangement.spacedBy(2.dp)) {
            Text(name, Modifier.fillMaxWidth(), c.text, fontSize = sizeOf(name, 17), fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, style = fromSide())
            Text(listOfNotNull(if (group == R.string.day_today) context.hour(reminder.due.toLocalTime()) else reminderText(context, reminder.due), reminder.repeat?.let { stringResource(nameOf(it)) }).joinToString(" · "), color = if (missed) c.red else c.muted, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        GlyphButton(R.drawable.ic_circle_check, stringResource(R.string.reminder_finish), tint = c.muted) { app.finish(note) }
    }
}
