package com.zeder11.kejian.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.zeder11.kejian.widget.KeJianWidgetProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootAndTimeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                try {
                    ReminderScheduler.sync(context)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                }
                try {
                    KeJianWidgetProvider.updateAll(context)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Throwable) {
                }
            } finally {
                pending.finish()
            }
        }
    }
}
