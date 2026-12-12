package io.github.lumberwizard.shopsync

import android.app.Application
import android.os.Build
import dagger.hilt.android.HiltAndroidApp
import io.github.lumberwizard.shopsync.crash.CrashRecorder
import java.io.File

@HiltAndroidApp
class ShopSyncApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashRecorder(
            directory = File(filesDir, "crashes"),
            deviceInfo = "android: ${Build.VERSION.SDK_INT}\ndevice: ${Build.MANUFACTURER} ${Build.MODEL}",
        ).install()
    }
}
