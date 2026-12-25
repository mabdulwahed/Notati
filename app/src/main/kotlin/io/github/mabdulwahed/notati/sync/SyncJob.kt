package io.github.mabdulwahed.notati.sync

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import io.github.mabdulwahed.notati.App
import io.github.mabdulwahed.notati.refreshWidgets
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch

/**
 * Goes on with syncing when the app is out of view, where Android stops it within seconds otherwise. Android runs it once there is a
 * network, again after a while if it failed, and also after the phone was off.
 */
class SyncJob : JobService() {
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as App
        work = MainScope().launch {
            val done = app.sync.finish(params.jobId == LARGE)
            // Another phone may have changed them.
            app.reminders.plan(); app.refreshWidgets()
            if (app.sync.waiting > 0) schedule(app, large = true)
            jobFinished(params, !done)
        }
        return true
    }

    /** The network is gone, or its time is over. What was sent is not sent again. */
    override fun onStopJob(params: JobParameters): Boolean { work?.cancel(); return true }

    companion object {
        internal const val SOON = 1
        internal const val LARGE = 2

        /** `large` is for the files that wait for Wi-Fi. */
        fun schedule(context: Context, large: Boolean = false) {
            val job = JobInfo.Builder(if (large) LARGE else SOON, ComponentName(context, SyncJob::class.java))
                .setRequiredNetworkType(if (large) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true).setExpedited(!large).build()
            try { context.getSystemService(JobScheduler::class.java).schedule(job) } catch (e: RuntimeException) { Log.w("SyncJob", "not scheduled", e) }
        }
    }
}
