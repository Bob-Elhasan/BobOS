package com.bobos.shell

import android.app.Application
import com.bobos.shell.home.AppCatalog
import com.bobos.shell.power.BobPower

/** Process start: warm the shared data every Bob OS surface reads. */
class BobApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppCatalog.start(this)
        BobPower.watch(this)
    }
}
