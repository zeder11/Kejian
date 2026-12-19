package com.zeder11.kejian

import android.app.Application
import com.zeder11.kejian.data.KeJianDatabase
import com.zeder11.kejian.data.ScheduleRepository
import com.zeder11.kejian.data.SettingsStore
import com.zeder11.kejian.reminder.ReminderScheduler
import com.zeder11.kejian.widget.KeJianWidgetProvider
import kotlinx.coroutines.CancellationException

internal suspend fun refreshScheduleOutputs(
    strict: Boolean, reminders: suspend () -> Unit, widgets: suspend () -> Unit
) {
    var failure: Exception? = null
    for (refresh in listOf(reminders, widgets)) {
        try {
            refresh()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (e: Exception) {
            if (failure == null) failure = e
        }
    }
    if (strict && failure != null) throw failure
}

class KeJianApplication : Application() {
    val database: KeJianDatabase by lazy { KeJianDatabase.create(this) }
    val settingsStore: SettingsStore by lazy { SettingsStore(this) }
    val repository: ScheduleRepository by lazy {
        ScheduleRepository(
            context = this,
            dao = database.scheduleDao(),
            settingsStore = settingsStore,
            afterRestore = { refreshSchedule(strict = true) },
            onDataChanged = { refreshSchedule(strict = false) }
        )
    }

    private suspend fun refreshSchedule(strict: Boolean) {
        refreshScheduleOutputs(strict,
            reminders = { ReminderScheduler.sync(this) },
            widgets = { KeJianWidgetProvider.updateAll(this, strict) }
        )
    }
}
