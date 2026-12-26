package io.github.mabdulwahed.notati

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import io.github.mabdulwahed.notati.ui.inAppLanguage

/** Android takes the microphone from an app that is not on screen, unless it says with a service that it records. */
class RecordingService : Service() {
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as App
        val words = inAppLanguage(app.prefs.english)
        getSystemService(NotificationManager::class.java).createNotificationChannel(NotificationChannel("recording", words.getString(R.string.record), NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, NotatiActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(this, "recording").setSmallIcon(R.drawable.ic_mic).setContentTitle(words.getString(R.string.recording)).setContentIntent(open).setOngoing(true).build()
        startForeground(1, note, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        running = this
        if (app.recorder.noteId == null) end()
        return START_NOT_STICKY
    }

    /** The app was swiped away: what was recorded is kept. */
    override fun onTaskRemoved(rootIntent: Intent?) { (application as App).recorder.finish() }

    override fun onDestroy() { if (running === this) running = null }

    companion object {
        private var running: RecordingService? = null
        /** A service that is still starting ends itself then. Android closes the app if it is stopped before it has shown its notification. */
        fun end() { running?.stopSelf() }
    }
}
