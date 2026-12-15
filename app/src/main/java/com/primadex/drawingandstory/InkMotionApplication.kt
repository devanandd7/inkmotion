package com.primadex.drawingandstory

import android.app.Application
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.clerk.api.Clerk
import com.clerk.api.ClerkConfigurationOptions
import com.primadex.drawingandstory.telemetry.InkMotionTelemetry
import com.primadex.drawingandstory.telemetry.MonthlyTelemetryWorker

/**
 * Application entry point:
 * - Installs crash interceptor & monthly telemetry lifecycle observer
 * - Schedules end-of-month MongoDB log uploader via WorkManager
 * - Initializes Clerk Android Auth when CLERK_PUBLISHABLE_KEY is configured
 */
class InkMotionApplication : Application() {

    override fun onCreate() {
        super.onCreate()

        InkMotionTelemetry.init(this)
        InkMotionTelemetry.installCrashHandler(this)

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                InkMotionTelemetry.onAppForeground()
            }

            override fun onStop(owner: LifecycleOwner) {
                InkMotionTelemetry.onAppBackground()
            }
        })

        MonthlyTelemetryWorker.schedule(this)

        val clerkKey = BuildConfig.CLERK_PUBLISHABLE_KEY.trim()
        if (clerkKey.isNotBlank()) {
            runCatching {
                Clerk.initialize(
                    context = this,
                    publishableKey = clerkKey,
                    options = ClerkConfigurationOptions(enableDebugMode = BuildConfig.DEBUG)
                )
            }.onFailure { err ->
                Log.e("InkMotionApp", "Clerk initialization failed", err)
                InkMotionTelemetry.trackError("Clerk.initialize", err.message ?: "Init failed", err)
            }
        }
    }
}
