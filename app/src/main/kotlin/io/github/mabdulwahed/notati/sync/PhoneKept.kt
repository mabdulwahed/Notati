package io.github.mabdulwahed.notati.sync

import android.content.SharedPreferences
import android.database.sqlite.SQLiteFullException
import android.system.ErrnoException
import android.system.OsConstants
import androidx.core.content.edit

/** The app's settings. Some of what is in them was written as a number or as yes and no, before they were only words. */
class PhoneKept(private val prefs: SharedPreferences) : Kept {
    override fun get(key: String) = prefs.all[key]?.toString()
    override fun put(vararg changes: Pair<String, String?>) = prefs.edit { for ((key, value) in changes) if (value == null) remove(key) else putString(key, value) }
}

fun isPhoneFull(e: Throwable) = e is SQLiteFullException || e is ErrnoException && e.errno == OsConstants.ENOSPC
