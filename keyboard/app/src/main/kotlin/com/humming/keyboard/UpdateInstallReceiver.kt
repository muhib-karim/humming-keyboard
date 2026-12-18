package com.humming.keyboard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.content.IntentCompat

class UpdateInstallReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION = "com.humming.keyboard.UPDATE_INSTALL_STATUS"
    }
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION) return
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                AppUpdate.onNeedsConfirm(context.applicationContext, confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> AppUpdate.onResult(true, null)
            else -> {
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status"
                AppUpdate.onResult(false, msg)
            }
        }
    }
}
