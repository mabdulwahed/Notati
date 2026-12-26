package io.github.mabdulwahed.notati.ui

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.withResumed
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.data.Folder
import io.github.mabdulwahed.notati.data.Store
import io.github.mabdulwahed.notati.data.isLocked
import io.github.mabdulwahed.notati.data.within

/**
 * Whether the app and the locked folders are open now. A folder's lock goes with it to the other devices, that of the
 * app is of this phone alone. It keeps eyes out, no more: the notes are stored and synced as all others are.
 */
class Lock(private val prefs: Prefs, private val clock: () -> Long = SystemClock::elapsedRealtime, private val phone: (Activity, String, (Boolean) -> Unit) -> Unit = ::askPhone) {
    var appOpen by mutableStateOf(!prefs.lockApp)
        private set
    /** All of them open together. */
    var foldersOpen by mutableStateOf(false)
        private set
    private var asking = false
    private var leftAt: Long? = null

    /** The app went out of view. The phone's own page for its code does that too. */
    fun left() { if (asking) return; leftAt = clock(); if (prefs.lockAfter == 0) close() }
    fun returned() { leftAt?.let { if (clock() - it >= prefs.lockAfter * 60_000L) close() }; leftAt = null }

    fun close() { appOpen = !prefs.lockApp; foldersOpen = false }

    /** Asks for the finger, the face or the phone's code, and does `work` if that went well. */
    fun ask(activity: Activity, title: String, work: () -> Unit) {
        if (asking) return
        asking = true
        phone(activity, title) { ok -> asking = false; if (ok) { leftAt = null; work() } }
    }

    fun openApp(activity: Activity) = ask(activity, activity.getString(R.string.app_locked)) { appOpen = true }
    fun openFolders(activity: Activity, then: () -> Unit = {}) = ask(activity, activity.getString(R.string.unlock_folders)) { foldersOpen = true; then() }

    /** The locked folders and all that is in them, whether they are open now or not. */
    fun locked(folders: List<Folder>): Set<String> = within(folders.filter(::isLocked).map { it.id }, folders)
    /** Whether it has a lock of its own. */
    fun isLocked(folder: Folder) = folder.isLocked || folder.id in prefs.lockedFolders

    fun lock(store: Store, folder: Folder, on: Boolean) {
        if (isLocked(folder) == on) return
        store.lock(folder.id, on)
        if (!on) prefs.dropLocked(setOf(folder.id))
    }

    companion object { val AFTER = listOf(0, 1, 5, 15) }
}

/** Without a screen lock on the phone there is nothing to ask for. Taking that off needs its code, so whoever did may come in. */
fun askPhone(activity: Activity, title: String, done: (Boolean) -> Unit) {
    if (!activity.hasScreenLock()) return done(true)
    BiometricPrompt.Builder(activity).setTitle(title).setAllowedAuthenticators(BIOMETRIC_WEAK or DEVICE_CREDENTIAL).setConfirmationRequired(false).build()
        .authenticate(CancellationSignal(), activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = done(true)
            override fun onAuthenticationError(code: Int, said: CharSequence?) = done(false)
        })
}

fun Context.hasScreenLock() = getSystemService(KeyguardManager::class.java).isDeviceSecure

/** Lies over everything, also over an open sheet, until it is unlocked. What is under it goes on where it was. */
@Composable
fun LockPage(title: String?, what: String, onBack: () -> Unit, onOpen: () -> Unit) {
    val c = LocalColors.current
    Dialog(onBack, DialogProperties(dismissOnClickOutside = false, usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        AsOnPage {
            Column(Modifier.fillMaxSize().background(c.page).safeDrawingPadding()) {
                if (title != null) {
                    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) { BackButton(stringResource(R.string.app_title), onClick = onBack) }
                    Text(title, Modifier.padding(18.dp, 4.dp).fillMaxWidth().semantics { heading() }, c.text, fontSize = 26.sp, fontWeight = FontWeight.Bold, style = fromSide())
                }
                Column(Modifier.weight(1f).fillMaxWidth().padding(24.dp), Arrangement.spacedBy(18.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                    Box(Modifier.size(88.dp).background(c.soft, CircleShape), Alignment.Center) { Glyph(R.drawable.ic_lock, null, c.accent, 38.dp) }
                    Text(what, color = c.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    Button(onOpen, Modifier.height(48.dp), colors = ButtonDefaults.buttonColors(c.fill, c.onFill)) {
                        Glyph(R.drawable.ic_fingerprint, null, c.onFill, 22.dp)
                        Spacer(Modifier.width(10.dp))
                        Text(stringResource(R.string.unlock), fontSize = 17.sp)
                    }
                }
            }
        }
    }
    // Asked for at once. After it was turned down, only by the button.
    val owner = LocalLifecycleOwner.current
    val open by rememberUpdatedState(onOpen)
    LaunchedEffect(Unit) { owner.lifecycle.withResumed { open() } }
}
