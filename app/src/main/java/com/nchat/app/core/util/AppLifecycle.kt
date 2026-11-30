package com.nchat.app.core.util

import android.app.Activity
import android.app.Application
import android.os.Bundle

/**
 * Whether NChat has a screen the user can see right now.
 *
 * This exists because of one platform contract: `startForegroundService()` obliges the service to
 * call `startForeground()` within about five seconds, and a phone that refuses the claim leaves the
 * app with a `RemoteServiceException` it cannot catch (TECNO KD7, Android 10, 1.0.82 **and** 1.0.83).
 *
 * `startService()` — legal while the app is visible — carries no such obligation, and the service
 * still puts itself in the foreground the moment it is created. Every call in NChat is started or
 * answered from a screen inside the app, so the safe path is also the normal path, and the
 * five-second contract stops being something the app can break.
 */
object AppLifecycle : Application.ActivityLifecycleCallbacks {

    @Volatile
    private var started = 0

    /** True while at least one activity is started (visible, possibly partly covered). */
    val isVisible: Boolean get() = started > 0

    fun install(application: Application) {
        application.registerActivityLifecycleCallbacks(this)
    }

    override fun onActivityStarted(activity: Activity) {
        started += 1
    }

    override fun onActivityStopped(activity: Activity) {
        if (started > 0) started -= 1
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
