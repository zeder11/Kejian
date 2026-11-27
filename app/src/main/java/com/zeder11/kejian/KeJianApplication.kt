package com.zeder11.kejian

import android.app.Application
import com.zeder11.kejian.data.KeJianDatabase
import com.zeder11.kejian.data.ScheduleRepository
import com.zeder11.kejian.data.SettingsStore
import com.zeder11.kejian.reminder.ReminderScheduler
import com.zeder11.kejian.widget.KeJianWidgetProvider
import kotlinx.coroutines.CancellationException

class KeJianApplication : Application() {
    val database: KeJianDatabase by lazy { KeJianDatabase.create(this) }
    val settingsStore: SettingsStore by lazy { SettingsStore(this) }
    val repository: ScheduleRepository by lazy {
        ScheduleRepository(
            context = this,
            dao = database.scheduleDao(),
            settingsStore = settingsStore,
            onDataChanged = {
                try {
                    ReminderScheduler.sync(this)
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Throwable) {
                }
                try {
                    KeJianWidgetProvider.updateAll(this)
                } catch (c: CancellationException) {
                    throw c
                } catch (_: Throwable) {
                }
            }
        )
    }
}
