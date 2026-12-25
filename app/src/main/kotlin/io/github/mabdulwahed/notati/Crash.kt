package io.github.mabdulwahed.notati

import android.content.Context
import android.content.Intent
import android.os.Build
import io.github.mabdulwahed.notati.ui.start
import java.io.File
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

/** What is known of the last time the app stopped by an error. It stays on the phone unless it is shared by hand. */
class Crashes(private val context: Context) {
    private val file = File(context.filesDir, "crash.txt")
    private val told = File(context.filesDir, "crash-told")

    val report get() = file.takeIf { it.exists() }?.readText()
    /** Whether to ask about it, which is done once. */
    val isNew get() = file.exists() && !told.exists()
    fun tell() { told.createNewFile() }

    /** Writes it down, then lets Android end the app as it would have. */
    fun watch() {
        val before = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            runCatching { keep(e) }
            before?.uncaughtException(thread, e)
        }
    }

    internal fun keep(e: Throwable) {
        val version = context.packageManager.getPackageInfo(context.packageName, 0).run { "$versionName ($longVersionCode)" }
        file.writeText("Notati $version\n${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}\n${LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS)}\n\n${placesOf(e)}")
        told.delete()
    }
}

/** The kinds of the errors and their places in the code. What an error says is left out, as it can hold words of a note. */
internal fun placesOf(e: Throwable): String = buildString {
    val seen = HashSet<Throwable>()
    var next: Throwable? = e
    while (next != null && seen.add(next)) {
        if (seen.size > 1) append("Caused by: ")
        append(next.javaClass.name).append('\n')
        for (place in next.stackTrace.take(40)) append("    at ").append(place).append('\n')
        next = next.cause
    }
}

fun Context.shareCrash(crashes: Crashes) {
    val text = crashes.report ?: return
    start(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_SUBJECT, "Notati").putExtra(Intent.EXTRA_TEXT, text), null))
}
