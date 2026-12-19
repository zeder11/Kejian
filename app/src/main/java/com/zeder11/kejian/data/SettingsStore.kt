package com.zeder11.kejian.data

import android.content.Context
import androidx.datastore.core.DataMigration
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

private val ecardToken = stringPreferencesKey("ecard_access_token")
private val ecardStudentId = stringPreferencesKey("ecard_student_id")
private val ecardRoomJson = stringPreferencesKey("ecard_bound_room_json")
private val ecardRoomName = stringPreferencesKey("ecard_bound_room_name")
private val ecardSessionEpoch = longPreferencesKey("ecard_session_epoch")
private val ecardRoomStudentId = stringPreferencesKey("ecard_room_student_id")
private val ecardRoomEpoch = longPreferencesKey("ecard_room_epoch")
private val ecardAutoSyncPaused = booleanPreferencesKey("ecard_auto_sync_paused")
private val ecardSessionKeys = listOf(
    ecardToken,
    ecardStudentId,
    ecardRoomJson,
    ecardRoomName,
    ecardSessionEpoch,
    ecardRoomStudentId,
    ecardRoomEpoch,
    ecardAutoSyncPaused
)

internal object ClearLegacyEcardSession : DataMigration<Preferences> {
    override suspend fun shouldMigrate(currentData: Preferences): Boolean =
        ecardSessionKeys.any { it in currentData }

    override suspend fun migrate(currentData: Preferences): Preferences =
        currentData.toMutablePreferences().apply { ecardSessionKeys.forEach { remove(it) } }

    override suspend fun cleanUp() = Unit
}

private val Context.settingsDataStore by preferencesDataStore(
    name = "settings",
    produceMigrations = { listOf(ClearLegacyEcardSession) }
)

private object EcardSessionStore {
    private var instance: DataStore<Preferences>? = null

    @Synchronized
    fun get(context: Context): DataStore<Preferences> =
        instance ?: PreferenceDataStoreFactory.create {
            File(context.applicationContext.noBackupFilesDir, "ecard_session.preferences_pb")
        }.also { instance = it }
}

data class EcardSessionCache(
    val accessToken: String = "",
    val boundRoomJson: String = "",
    val boundRoomName: String = "",
    val studentId: String = "",
    val sessionEpoch: Long = 0L,
    val roomStudentId: String = "",
    val roomEpoch: Long = 0L,
    val autoSyncPaused: Boolean = false
)

internal data class UpdatePreferences(
    val autoCheckEnabled: Boolean,
    val lastCheckedAtMs: Long,
    val ignoredVersion: String
)

internal fun shouldAutoCheckUpdate(
    enabled: Boolean,
    lastCheckedAtMs: Long,
    nowMs: Long,
    minIntervalMs: Long = 24L * 60 * 60 * 1_000
): Boolean {
    if (!enabled || nowMs <= 0L) return false
    if (lastCheckedAtMs <= 0L || lastCheckedAtMs > nowMs) return true
    return nowMs - lastCheckedAtMs >= minIntervalMs
}

class SettingsStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }

    // Only the display titles are cached. Undated rows never become calendar or reminder events.
    private val titleList = ListSerializer(String.serializer())
    internal val pendingExamTitles = context.settingsDataStore.data
        .map { it[Keys.PENDING_EXAM_TITLES] }
        .distinctUntilChanged()
        .map { raw ->
            if (raw == null) emptyList()
            else runCatching { json.decodeFromString(titleList, raw) }.getOrDefault(emptyList())
        }

    internal suspend fun savePendingExamTitles(titles: List<String>) {
        context.settingsDataStore.edit { p ->
            if (titles.isEmpty()) p.remove(Keys.PENDING_EXAM_TITLES)
            else p[Keys.PENDING_EXAM_TITLES] = json.encodeToString(titleList, titles)
        }
    }

    val settings: Flow<SemesterSettings> = context.settingsDataStore.data.map { p ->
        val today = LocalDate.now()
        val defaultMonday = if (!today.isBefore(LocalDate.of(2026, 8, 24)) && today.isBefore(LocalDate.of(2027, 2, 1))) {
            SampleData.SIT_2026_FALL_FIRST_MONDAY
        } else {
            today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        }
        val periods = p[Keys.PERIODS]?.let { raw ->
            runCatching {
                json.decodeFromString(ListSerializer(PeriodTime.serializer()), raw)
            }.getOrNull()
        }?.takeIf { it.isNotEmpty() } ?: defaultPeriodTimes()
        SemesterSettings(
            firstWeekMonday = p[Keys.FIRST_MONDAY] ?: defaultMonday.toString(),
            totalWeeks = p[Keys.TOTAL_WEEKS] ?: 20,
            periods = periods
        )
    }

    val reminderSettings: Flow<ReminderSettings> = context.settingsDataStore.data.map { p ->
        ReminderSettings(
            enabled = p[Keys.REMINDER_ENABLED] ?: false,
            minutesBefore = (p[Keys.REMINDER_MINUTES] ?: 15).coerceIn(0, 60),
            examReminderEnabled = p[Keys.EXAM_REMINDER_ENABLED] ?: true,
            examDayBeforeEnabled = p[Keys.EXAM_DAY_BEFORE_ENABLED] ?: true,
            examMinutesBefore = (p[Keys.EXAM_REMINDER_MINUTES] ?: 60).coerceIn(0, 240),
            ongoingClassNotification = p[Keys.ONGOING_CLASS_NOTIFICATION] ?: false,
            weeklyOnlineReminderEnabled = p[Keys.WEEKLY_ONLINE_REMINDER] ?: false,
            activityReminderEnabled = p[Keys.ACTIVITY_REMINDER_ENABLED] ?: false,
            xiaomiFocusEnabled = p[Keys.XIAOMI_FOCUS_ENABLED] ?: false,
            alarmClockMode = p[Keys.ALARM_CLOCK_MODE] ?: com.zeder11.kejian.reminder.ReminderScheduler.isXiaomiOrHyperOs()
        )
    }

    val campusProfile: Flow<CampusProfile> = context.settingsDataStore.data.map { p ->
        p[Keys.CAMPUS_PROFILE]?.let { raw ->
            runCatching { json.decodeFromString(CampusProfile.serializer(), raw) }.getOrNull()
        } ?: CampusProfile()
    }

    val appearanceSettings: Flow<AppearanceSettings> = context.settingsDataStore.data.map { p ->
        p[Keys.APPEARANCE_SETTINGS]?.let { raw ->
            runCatching { json.decodeFromString(AppearanceSettings.serializer(), raw) }.getOrNull()
        } ?: AppearanceSettings()
    }

    internal val updatePreferences: Flow<UpdatePreferences> =
        context.settingsDataStore.data.map { it.toUpdatePreferences() }

    internal suspend fun setAutoCheckUpdateEnabled(enabled: Boolean) {
        context.settingsDataStore.edit { it[Keys.AUTO_CHECK_UPDATE_ENABLED] = enabled }
    }

    internal suspend fun recordUpdateCheck(timeMs: Long): UpdatePreferences =
        context.settingsDataStore.edit { it[Keys.LAST_UPDATE_CHECK_AT_MS] = timeMs }.toUpdatePreferences()

    internal suspend fun setIgnoredUpdateVersion(versionName: String) {
        context.settingsDataStore.edit { it[Keys.IGNORED_UPDATE_VERSION] = versionName }
    }

    private fun Preferences.toUpdatePreferences(): UpdatePreferences =
        UpdatePreferences(
            autoCheckEnabled = this[Keys.AUTO_CHECK_UPDATE_ENABLED] ?: true,
            lastCheckedAtMs = this[Keys.LAST_UPDATE_CHECK_AT_MS] ?: 0L,
            ignoredVersion = this[Keys.IGNORED_UPDATE_VERSION].orEmpty()
        )

    suspend fun saveSettings(value: SemesterSettings) {
        context.settingsDataStore.edit { p ->
            p[Keys.FIRST_MONDAY] = value.firstWeekMonday
            p[Keys.TOTAL_WEEKS] = value.totalWeeks
            p[Keys.PERIODS] = json.encodeToString(ListSerializer(PeriodTime.serializer()), value.periods)
        }
    }

    suspend fun saveReminderSettings(value: ReminderSettings) {
        context.settingsDataStore.edit { p ->
            p[Keys.REMINDER_ENABLED] = value.enabled
            p[Keys.REMINDER_MINUTES] = value.minutesBefore.coerceIn(0, 60)
            p[Keys.EXAM_REMINDER_ENABLED] = value.examReminderEnabled
            p[Keys.EXAM_DAY_BEFORE_ENABLED] = value.examDayBeforeEnabled
            p[Keys.EXAM_REMINDER_MINUTES] = value.examMinutesBefore.coerceIn(0, 240)
            p[Keys.ONGOING_CLASS_NOTIFICATION] = value.ongoingClassNotification
            p[Keys.WEEKLY_ONLINE_REMINDER] = value.weeklyOnlineReminderEnabled
            p[Keys.ACTIVITY_REMINDER_ENABLED] = value.activityReminderEnabled
            p[Keys.XIAOMI_FOCUS_ENABLED] = value.xiaomiFocusEnabled
            p[Keys.ALARM_CLOCK_MODE] = value.alarmClockMode
        }
    }

    suspend fun saveCampusProfile(value: CampusProfile) {
        context.settingsDataStore.edit { p ->
            p[Keys.CAMPUS_PROFILE] = json.encodeToString(CampusProfile.serializer(), value)
        }
    }

    suspend fun saveAppearanceSettings(value: AppearanceSettings) {
        context.settingsDataStore.edit { p ->
            p[Keys.APPEARANCE_SETTINGS] = json.encodeToString(AppearanceSettings.serializer(), value)
        }
    }

    suspend fun wasSeeded(): Boolean = context.settingsDataStore.data.first()[Keys.SEEDED] ?: false

    suspend fun readEcardSession(): EcardSessionCache {
        val p = EcardSessionStore.get(context).data.first()
        return EcardSessionCache(
            accessToken = p[ecardToken].orEmpty(),
            boundRoomJson = p[ecardRoomJson].orEmpty(),
            boundRoomName = p[ecardRoomName].orEmpty(),
            studentId = p[ecardStudentId].orEmpty(),
            sessionEpoch = p[ecardSessionEpoch] ?: 0L,
            roomStudentId = p[ecardRoomStudentId].orEmpty(),
            roomEpoch = p[ecardRoomEpoch] ?: 0L,
            autoSyncPaused = p[ecardAutoSyncPaused] ?: false
        )
    }

    suspend fun saveEcardSession(
        accessToken: String? = null,
        boundRoomJson: String? = null,
        boundRoomName: String? = null,
        preserveRoomBinding: Boolean = false,
        studentId: String? = null,
        autoSyncPaused: Boolean? = null,
        resetAccount: Boolean = false
    ) {
        EcardSessionStore.get(context).edit { p ->
            val current = EcardSessionCache(
                accessToken = p[ecardToken].orEmpty(),
                boundRoomJson = p[ecardRoomJson].orEmpty(),
                boundRoomName = p[ecardRoomName].orEmpty(),
                studentId = p[ecardStudentId].orEmpty(),
                sessionEpoch = p[ecardSessionEpoch] ?: 0L,
                roomStudentId = p[ecardRoomStudentId].orEmpty(),
                roomEpoch = p[ecardRoomEpoch] ?: 0L,
                autoSyncPaused = p[ecardAutoSyncPaused] ?: false
            )
            val updated = computeUpdatedEcardSession(
                current = current,
                accessToken = accessToken,
                boundRoomJson = boundRoomJson,
                boundRoomName = boundRoomName,
                preserveRoomBinding = preserveRoomBinding,
                studentId = studentId,
                autoSyncPaused = autoSyncPaused,
                resetAccount = resetAccount
            )
            if (updated.accessToken.isBlank()) p.remove(ecardToken) else p[ecardToken] = updated.accessToken
            if (updated.studentId.isBlank()) p.remove(ecardStudentId) else p[ecardStudentId] = updated.studentId
            if (updated.boundRoomJson.isBlank()) p.remove(ecardRoomJson) else p[ecardRoomJson] = updated.boundRoomJson
            if (updated.boundRoomName.isBlank()) p.remove(ecardRoomName) else p[ecardRoomName] = updated.boundRoomName
            p[ecardSessionEpoch] = updated.sessionEpoch
            if (updated.roomStudentId.isBlank()) p.remove(ecardRoomStudentId) else p[ecardRoomStudentId] = updated.roomStudentId
            p[ecardRoomEpoch] = updated.roomEpoch
            p[ecardAutoSyncPaused] = updated.autoSyncPaused
        }
    }

    suspend fun clearEcardAccessToken(
        expectedToken: String,
        expectedSessionEpoch: Long? = null
    ): Boolean {
        var cleared = false
        EcardSessionStore.get(context).edit { p ->
            val epoch = p[ecardSessionEpoch] ?: 0L
            if (p[ecardToken] == expectedToken && (expectedSessionEpoch == null || epoch == expectedSessionEpoch)) {
                p.remove(ecardToken)
                p.remove(ecardStudentId)
                p[ecardSessionEpoch] = epoch + 1L
                cleared = true
            }
        }
        return cleared
    }

    suspend fun setEcardAutoSyncPaused(paused: Boolean) {
        EcardSessionStore.get(context).edit { p ->
            p[ecardAutoSyncPaused] = paused
        }
    }

    suspend fun clearEcardSession(
        clearRoomBinding: Boolean = true,
        pauseAutoSync: Boolean? = null
    ) {
        EcardSessionStore.get(context).edit { p ->
            p.remove(ecardToken)
            p.remove(ecardStudentId)
            p[ecardSessionEpoch] = (p[ecardSessionEpoch] ?: 0L) + 1L
            if (clearRoomBinding) {
                val hadRoom = !p[ecardRoomJson].isNullOrBlank() || !p[ecardRoomStudentId].isNullOrBlank()
                p.remove(ecardRoomJson)
                p.remove(ecardRoomName)
                p.remove(ecardRoomStudentId)
                if (hadRoom) {
                    p[ecardRoomEpoch] = (p[ecardRoomEpoch] ?: 0L) + 1L
                }
            }
            if (pauseAutoSync != null) {
                p[ecardAutoSyncPaused] = pauseAutoSync
            }
        }
    }

    suspend fun markSeeded(clearPendingExams: Boolean = false) {
        context.settingsDataStore.edit {
            it[Keys.SEEDED] = true
            if (clearPendingExams) it.remove(Keys.PENDING_EXAM_TITLES)
        }
    }

    /** One-time safe upgrade from old 0.4.x generic bell schedule / Sept-07 Monday / retired myportal. */
    suspend fun migrateSit2026DefaultsIfNeeded(maxUsedPeriod: Int): Boolean {
        var changed = false
        context.settingsDataStore.edit { p ->
            if (p[Keys.ECARD_DEFAULT_MIGRATED] != true) {
                val rawProfile = p[Keys.CAMPUS_PROFILE]
                if (rawProfile != null) {
                    val decodedProfile = runCatching {
                        json.decodeFromString(CampusProfile.serializer(), rawProfile)
                    }.getOrNull()
                    val currentUrl = decodedProfile?.campusCardPortalUrl?.trimEnd('/').orEmpty()
                    if (decodedProfile != null && (currentUrl.isBlank() || currentUrl == "https://myportal.sit.edu.cn" || currentUrl == SitPortalUrls.EPORTAL_HOME)) {
                        p[Keys.CAMPUS_PROFILE] = json.encodeToString(
                            CampusProfile.serializer(),
                            decodedProfile.copy(campusCardPortalUrl = SitPortalUrls.ECARD_BILLS)
                        )
                        changed = true
                    }
                }
                p[Keys.ECARD_DEFAULT_MIGRATED] = true
            }
            if (p[Keys.SIT_2026_MIGRATED] == true) return@edit
            if (p[Keys.FIRST_MONDAY] == "2026-09-07") {
                p[Keys.FIRST_MONDAY] = SampleData.SIT_2026_FALL_FIRST_MONDAY.toString()
                changed = true
            }
            val rawPeriods = p[Keys.PERIODS]
            if (rawPeriods != null) {
                val decoded = runCatching {
                    json.decodeFromString(ListSerializer(PeriodTime.serializer()), rawPeriods)
                }.getOrNull()
                if (decoded == legacyGenericPeriodTimes()) {
                    val upgraded = if (maxUsedPeriod >= 12) {
                        fengxianPeriodTimes() + PeriodTime(12, "20:30", "21:15")
                    } else {
                        fengxianPeriodTimes()
                    }
                    p[Keys.PERIODS] = json.encodeToString(ListSerializer(PeriodTime.serializer()), upgraded)
                    changed = true
                }
            }
            p[Keys.SIT_2026_MIGRATED] = true
        }
        return changed
    }

    private object Keys {
        val PENDING_EXAM_TITLES = stringPreferencesKey("pending_exam_titles")
        val FIRST_MONDAY: Preferences.Key<String> = stringPreferencesKey("first_week_monday")
        val TOTAL_WEEKS: Preferences.Key<Int> = intPreferencesKey("total_weeks")
        val PERIODS: Preferences.Key<String> = stringPreferencesKey("period_times")
        val SEEDED: Preferences.Key<Boolean> = booleanPreferencesKey("sample_seeded")
        val SIT_2026_MIGRATED: Preferences.Key<Boolean> = booleanPreferencesKey("sit_2026_calendar_migrated")
        val ECARD_DEFAULT_MIGRATED: Preferences.Key<Boolean> = booleanPreferencesKey("ecard_default_url_migrated")
        val REMINDER_ENABLED: Preferences.Key<Boolean> = booleanPreferencesKey("reminder_enabled")
        val REMINDER_MINUTES: Preferences.Key<Int> = intPreferencesKey("reminder_minutes")
        val EXAM_REMINDER_ENABLED: Preferences.Key<Boolean> = booleanPreferencesKey("exam_reminder_enabled")
        val EXAM_DAY_BEFORE_ENABLED: Preferences.Key<Boolean> = booleanPreferencesKey("exam_day_before_enabled")
        val EXAM_REMINDER_MINUTES: Preferences.Key<Int> = intPreferencesKey("exam_reminder_minutes")
        val ONGOING_CLASS_NOTIFICATION: Preferences.Key<Boolean> = booleanPreferencesKey("ongoing_class_notification")
        val WEEKLY_ONLINE_REMINDER: Preferences.Key<Boolean> = booleanPreferencesKey("weekly_online_reminder")
        val ACTIVITY_REMINDER_ENABLED: Preferences.Key<Boolean> = booleanPreferencesKey("activity_reminder_enabled")
        val XIAOMI_FOCUS_ENABLED: Preferences.Key<Boolean> = booleanPreferencesKey("xiaomi_focus_enabled")
        val ALARM_CLOCK_MODE: Preferences.Key<Boolean> = booleanPreferencesKey("alarm_clock_mode")
        val CAMPUS_PROFILE: Preferences.Key<String> = stringPreferencesKey("campus_profile")
        val APPEARANCE_SETTINGS: Preferences.Key<String> = stringPreferencesKey("appearance_settings")
        val AUTO_CHECK_UPDATE_ENABLED = booleanPreferencesKey("auto_check_update_enabled")
        val LAST_UPDATE_CHECK_AT_MS = longPreferencesKey("last_update_check_at_ms")
        val IGNORED_UPDATE_VERSION = stringPreferencesKey("ignored_update_version")
    }

    companion object {
        internal fun computeUpdatedEcardSession(
            current: EcardSessionCache,
            accessToken: String? = null,
            boundRoomJson: String? = null,
            boundRoomName: String? = null,
            preserveRoomBinding: Boolean = false,
            studentId: String? = null,
            autoSyncPaused: Boolean? = null,
            resetAccount: Boolean = false
        ): EcardSessionCache {
            val previous = if (resetAccount) {
                val hadRoom = current.boundRoomJson.isNotBlank() || current.roomStudentId.isNotBlank()
                EcardSessionCache(
                    sessionEpoch = current.sessionEpoch + 1L,
                    roomEpoch = current.roomEpoch + if (hadRoom) 1L else 0L,
                    autoSyncPaused = current.autoSyncPaused
                )
            } else {
                current
            }
            val cleanToken = accessToken?.trim()?.takeIf { it.isNotBlank() }
            val cleanId = studentId?.trim()?.takeIf { it.isNotBlank() }
            val prevToken = previous.accessToken.trim()
            val prevId = previous.studentId.trim()
            val prevRoomOwner = previous.roomStudentId.trim().ifBlank { prevId }
            val replacingWithDifferentToken = cleanToken != null && prevToken != cleanToken
            val ownerChanged = cleanId != null && prevId.isNotBlank() && prevId != cleanId
            val roomOwnerChanged = cleanId != null && prevRoomOwner.isNotBlank() && prevRoomOwner != cleanId
            val confirmedSameRoomOwner = cleanId != null && prevRoomOwner.isNotBlank() && prevRoomOwner == cleanId
            val dropRoom = ownerChanged ||
                roomOwnerChanged ||
                (replacingWithDifferentToken && (!preserveRoomBinding || !confirmedSameRoomOwner))
            var nextRoomJson = if (dropRoom) "" else previous.boundRoomJson
            var nextRoomName = if (dropRoom) "" else previous.boundRoomName
            val nextToken = cleanToken ?: previous.accessToken
            val nextId = when {
                cleanId != null && (cleanToken != null || prevToken.isNotBlank()) -> cleanId
                replacingWithDifferentToken -> ""
                else -> previous.studentId
            }
            boundRoomJson?.trim()?.takeIf { it.isNotBlank() }?.let { nextRoomJson = it }
            boundRoomName?.trim()?.takeIf { it.isNotBlank() }?.let { nextRoomName = it }
            val nextRoomStudentId = if (nextRoomJson.isBlank()) {
                ""
            } else {
                cleanId ?: nextId.ifBlank { if (dropRoom) "" else previous.roomStudentId.trim() }
            }
            val nextEpoch = if (replacingWithDifferentToken || ownerChanged) {
                previous.sessionEpoch + 1L
            } else {
                previous.sessionEpoch
            }
            val roomBindingChanged = nextRoomJson != previous.boundRoomJson ||
                (dropRoom && (previous.boundRoomJson.isNotBlank() || previous.roomStudentId.isNotBlank()))
            val nextRoomEpoch = if (roomBindingChanged) {
                previous.roomEpoch + 1L
            } else {
                previous.roomEpoch
            }
            val nextAutoSyncPaused = autoSyncPaused ?: previous.autoSyncPaused
            return EcardSessionCache(
                accessToken = nextToken,
                boundRoomJson = nextRoomJson,
                boundRoomName = nextRoomName,
                studentId = nextId,
                sessionEpoch = nextEpoch,
                roomStudentId = nextRoomStudentId,
                roomEpoch = nextRoomEpoch,
                autoSyncPaused = nextAutoSyncPaused
            )
        }
    }
}
