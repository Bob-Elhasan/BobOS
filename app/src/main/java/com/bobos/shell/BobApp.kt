package com.bobos.shell

import android.app.Application
import com.bobos.shell.home.AppCatalog
import com.bobos.shell.power.BobPower

/** Process start: warm the shared data every Bob OS surface reads. */
class BobApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashGuard.install(this)
        CrashGuard.onLowMemory = { com.bobos.shell.shell.Thumbnails.clear() }
        AppCatalog.start(this)
        BobPower.watch(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // Previews are only a nicety: drop them first when Android asks for memory.
        if (level >= TRIM_MEMORY_RUNNING_LOW) com.bobos.shell.shell.Thumbnails.clear()
    }
}
