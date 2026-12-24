package com.arvqa.novelreader.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import com.arvqa.novelreader.R
import com.arvqa.novelreader.feedback.SessionLog
import java.io.IOException
import java.util.concurrent.TimeUnit

private const val CHANNEL = "updates"

/** Checks GitHub once a day, when online and the battery isn't low, and notifies about a newer release once. */
class UpdateWorker(context: Context, params: WorkerParameters) : Worker(context, params) {

    override fun doWork(): Result {
        val prefs = updatePrefs(applicationContext)
        val (release, etag) = try {
            latestRelease(prefs.getString("etag", null))
        } catch (e: IOException) {
            SessionLog.log("Update check failed: ${e.javaClass.simpleName}: ${e.message}", e)
            null
        } ?: return Result.success() // Unchanged since the last check, or offline: try again tomorrow.
        val current = applicationContext.packageManager
            .getPackageInfo(applicationContext.packageName, 0).versionName.orEmpty()
        SessionLog.log("Update check: latest is ${release.tag}")
        if (isNewer(release.tag, current) && prefs.getString("notified", null) != release.tag) {
            notify(release)
            prefs.edit().putString("notified", release.tag).apply()
        }
        prefs.edit().putString("etag", etag).apply()
        return Result.success()
    }

    private fun notify(release: Release) {
        val context = applicationContext
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val download = PendingIntent.getActivity(
            context, 0,
            Intent(Intent.ACTION_VIEW, Uri.parse(release.downloadUrl)),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notes = plainNotes(release.notes)
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_reader_mode)
            .setContentTitle("NovelReader ${release.tag} is available")
            .setContentText("Tap to download")
            .setStyle(Notification.BigTextStyle().bigText("Tap to download.\n\n$notes"))
            .setContentIntent(download)
            .setAutoCancel(true)
            .build()
        manager.notify(1, notification)
    }

    companion object {
        fun schedule(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequest.Builder(UpdateWorker::class.java, 1, TimeUnit.DAYS)
                .setConstraints(constraints)
                .build()
            WorkManager.getInstance(context)
                .enqueueUniquePeriodicWork("update-check", ExistingPeriodicWorkPolicy.KEEP, request)
        }
    }
}

fun updatePrefs(context: Context) = context.getSharedPreferences("update", Context.MODE_PRIVATE)
