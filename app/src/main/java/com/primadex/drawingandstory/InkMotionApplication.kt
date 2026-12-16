package com.primadex.drawingandstory

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.primadex.drawingandstory.auth.SupabaseAuthManager
import com.primadex.drawingandstory.billing.BillingManager
import com.primadex.drawingandstory.telemetry.InkMotionTelemetry
import com.primadex.drawingandstory.telemetry.MonthlyTelemetryWorker

/**
 * Application entry point:
 * - Installs crash interceptor & monthly telemetry lifecycle observer
 * - Schedules end-of-month MongoDB log uploader via WorkManager
 * - Initializes Supabase Auth & account/wallet sync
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
        SupabaseAuthManager.init(this)
        BillingManager.init(this, SupabaseAuthManager.state.value.user?.id)
    }
}
