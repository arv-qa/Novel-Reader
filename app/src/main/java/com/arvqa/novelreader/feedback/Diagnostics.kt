package com.arvqa.novelreader.feedback

import android.app.Activity
import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.webkit.WebView
import androidx.annotation.RequiresApi
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.concurrent.thread

/** Logs the phone and app this run is on, how the last run ended, crashes, and the app being opened and closed. */
fun logDiagnostics(app: Application) {
    val crashed = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, error ->
        SessionLog.log("The app crashed", error)
        SessionLog.flush()
        crashed?.uncaughtException(thread, error)
    }
    app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, state: Bundle?) = SessionLog.log("Screen created, restored ${state != null}")
        override fun onActivityStarted(activity: Activity) = SessionLog.log("App on screen")
        override fun onActivityStopped(activity: Activity) = SessionLog.log("App off screen")
        override fun onActivityDestroyed(activity: Activity) = SessionLog.log("Screen closed")
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
    })
    app.registerComponentCallbacks(object : ComponentCallbacks2 {
        override fun onTrimMemory(level: Int) = SessionLog.log("Android asks to free memory, level $level")
        override fun onConfigurationChanged(new: Configuration) = Unit

        @Deprecated("Android calls onTrimMemory instead")
        override fun onLowMemory() = Unit
    })
    thread(name = "diagnostics") { logPhone(app) }
}

private fun logPhone(app: Application) {
    val info = app.packageManager.getPackageInfo(app.packageName, 0)
    val manager = app.getSystemService(ActivityManager::class.java)
    val memory = ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
    SessionLog.log("App started: version ${info.versionName} (${info.longVersionCode}), ${if (info.firstInstallTime == info.lastUpdateTime) "installed" else "updated"} ${at(info.lastUpdateTime)}")
    SessionLog.log("Phone: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.SUPPORTED_ABIS.joinToString()}")
    SessionLog.log("WebView ${WebView.getCurrentWebViewPackage()?.versionName}, memory ${memory.availMem / MB} of ${memory.totalMem / MB} MB free, storage ${app.filesDir.usableSpace / MB} MB free")
    if (Build.VERSION.SDK_INT >= 30) {
        manager.getHistoricalProcessExitReasons(null, 0, 1).firstOrNull()?.let {
            SessionLog.log("Last run ended ${at(it.timestamp)}: ${reason(it)}, status ${it.status}, ${it.pss / 1024} MB used${it.description?.let { why -> ", $why" }.orEmpty()}")
        }
    }
}

private const val MB = 1024L * 1024

/** The month by name, as the log's scrubber takes a date in numbers for a phone number. */
private fun at(millis: Long) = DateTimeFormatter.ofPattern("d MMM HH:mm:ss").format(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()))

@RequiresApi(30)
private fun reason(exit: ApplicationExitInfo) = when (exit.reason) {
    ApplicationExitInfo.REASON_CRASH -> "crashed"
    ApplicationExitInfo.REASON_CRASH_NATIVE -> "crashed in native code"
    ApplicationExitInfo.REASON_ANR -> "stopped responding"
    ApplicationExitInfo.REASON_LOW_MEMORY -> "Android needed memory"
    ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "used too much of the phone"
    ApplicationExitInfo.REASON_USER_REQUESTED -> "closed by the reader or an update"
    ApplicationExitInfo.REASON_EXIT_SELF -> "closed itself"
    else -> "reason ${exit.reason}"
}
