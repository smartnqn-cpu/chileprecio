package com.angel.chileprecio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.angel.chileprecio.data.UpdateScheduler

/**
 * Al reiniciar el teléfono se reprograman las actualizaciones por Wi-Fi.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            UpdateScheduler.ensureScheduled(context)
        }
    }
}
