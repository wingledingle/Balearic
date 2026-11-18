package dev.balearic

import android.app.Application
import android.content.Context
import dev.balearic.shell.Shell
import rikka.shizuku.Shizuku

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        ctx = this
        Settings.init(this)
        AuditLog.init(this)
        Shizuku.addBinderReceivedListenerSticky { Shell.ensureBound() }
        Shizuku.addBinderDeadListener { Shell.onBinderDead() }
        Shizuku.addRequestPermissionResultListener { _, _ -> Shell.ensureBound() }
    }

    companion object {
        lateinit var ctx: Context
            private set
    }
}
