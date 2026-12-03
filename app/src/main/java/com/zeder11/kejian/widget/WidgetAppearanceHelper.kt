package com.zeder11.kejian.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import com.zeder11.kejian.MainActivity
import com.zeder11.kejian.R
import com.zeder11.kejian.data.AppearanceSettings
import com.zeder11.kejian.reminder.ReminderScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

internal data class WidgetThemeColors(
    val isNight: Boolean,
    val surfaceColor: Int,
    val borderColor: Int,
    val primaryColor: Int,
    val inkColor: Int,
    val secondaryInkColor: Int,
    val fillAlphaByte: Int
)

internal object WidgetAppearanceHelper {
    private val COURSE_ACCENTS_LIGHT = intArrayOf(
        0xFF3E7CB1.toInt(), 0xFF3A845C.toInt(), 0xFFB0842A.toInt(),
        0xFFA75370.toInt(), 0xFF725EA8.toInt(), 0xFF5D7F47.toInt()
    )
    private val COURSE_ACCENTS_DARK = intArrayOf(
        0xFF83BCE8.toInt(), 0xFF88CFA5.toInt(), 0xFFE3C374.toInt(),
        0xFFE19BB2.toInt(), 0xFFB9A6E6.toInt(), 0xFFA4C68D.toInt()
    )

    fun resolveTheme(context: Context, appearance: AppearanceSettings): WidgetThemeColors {
        val isNight = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val fillAlphaByte = (appearance.widgetBackgroundAlpha.coerceIn(0.45f, 1.0f) * 255f).toInt().coerceIn(90, 255)
        if (appearance.widgetUseDynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return WidgetThemeColors(
                isNight = isNight,
                surfaceColor = context.getColor(
                    if (isNight) android.R.color.system_neutral1_900 else android.R.color.system_neutral1_10
                ),
                borderColor = context.getColor(
                    if (isNight) android.R.color.system_neutral2_700 else android.R.color.system_neutral2_200
                ),
                primaryColor = context.getColor(
                    if (isNight) android.R.color.system_accent1_200 else android.R.color.system_accent1_600
                ),
                inkColor = context.getColor(
                    if (isNight) android.R.color.system_neutral1_100 else android.R.color.system_neutral1_900
                ),
                secondaryInkColor = context.getColor(
                    if (isNight) android.R.color.system_neutral2_300 else android.R.color.system_neutral2_600
                ),
                fillAlphaByte = fillAlphaByte
            )
        }
        return WidgetThemeColors(
            isNight = isNight,
            surfaceColor = ContextCompat.getColor(context, R.color.widget_surface),
            borderColor = ContextCompat.getColor(context, R.color.widget_border),
            primaryColor = ContextCompat.getColor(context, R.color.widget_primary),
            inkColor = ContextCompat.getColor(context, R.color.widget_ink),
            secondaryInkColor = ContextCompat.getColor(context, R.color.widget_secondary_ink),
            fillAlphaByte = fillAlphaByte
        )
    }

    fun applyContainerTheme(views: RemoteViews, theme: WidgetThemeColors) {
        views.setInt(R.id.widget_bg_fill, "setColorFilter", theme.surfaceColor)
        views.setInt(R.id.widget_bg_fill, "setImageAlpha", theme.fillAlphaByte)
        views.setInt(R.id.widget_bg_stroke, "setColorFilter", theme.borderColor)
        views.setInt(R.id.widget_pay_qr_button, "setColorFilter", theme.primaryColor)
    }

    fun courseAccentColor(colorIndex: Int, isNight: Boolean): Int {
        val palette = if (isNight) COURSE_ACCENTS_DARK else COURSE_ACCENTS_LIGHT
        return palette[((colorIndex % palette.size) + palette.size) % palette.size]
    }

    fun launchShortcutIntent(context: Context, requestCode: Int, uriString: String): PendingIntent {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uriString), context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun hasAnyPinnedWidgets(context: Context): Boolean = runCatching {
        val manager = AppWidgetManager.getInstance(context)
        manager.getAppWidgetIds(ComponentName(context, KeJianWidgetProvider::class.java)).isNotEmpty() ||
            manager.getAppWidgetIds(ComponentName(context, TodayListWidgetProvider::class.java)).isNotEmpty() ||
            manager.getAppWidgetIds(ComponentName(context, WeekGridWidgetProvider::class.java)).isNotEmpty()
    }.getOrDefault(false)

    fun runProviderUpdate(
        provider: BroadcastReceiver,
        context: Context,
        block: suspend () -> Unit
    ) {
        val pending = provider.goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                try {
                    block()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                }
                try {
                    ReminderScheduler.syncWidgetBoundary(context)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                }
            } finally {
                pending.finish()
            }
        }
    }
}
