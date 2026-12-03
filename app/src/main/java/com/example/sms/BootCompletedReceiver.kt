package com.example.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.example.data.local.EncryptedTokenStore
import com.example.worker.SmsSyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Restores the 24/7 SMS Monitor foreground service and periodic WorkManager sync after reboot.
 */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) {
            return
        }

        val appContext = context.applicationContext
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                val state = EncryptedTokenStore(appContext).getStateOnce()
                if (state.termsAccepted && state.isPaired) {
                    SmsSyncScheduler.ensurePeriodicSync(appContext)
                    if (state.backgroundServiceEnabled) {
                        SmsMonitorService.startOrUpdate(appContext, state.enabledChannelCount)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
