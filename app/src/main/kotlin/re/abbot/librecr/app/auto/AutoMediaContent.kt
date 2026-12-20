package re.abbot.librecr.app.auto

import android.content.Context
import android.content.res.Configuration
import android.media.MediaMetadata
import android.text.format.DateFormat
import re.abbot.librecr.app.R
import re.abbot.librecr.app.data.AutoMediaTheme
import re.abbot.librecr.app.live.LiveUpdateFormatter
import re.abbot.librecr.app.log.BleLog
import re.abbot.librecr.app.widget.GlucoseWidgetUi
import re.abbot.librecr.app.widget.WidgetReadingStatus
import re.abbot.librecr.app.widget.statusLabel
import re.abbot.librecr.app.widget.supportingText
import java.util.Date

internal const val GLUCOSE_MEDIA_ID = "glucose"
internal const val MINUTE_MS = 60_000L

/** MediaBrowserService has no CarContext. Android Auto themes its own text and controls. */
internal fun autoMediaContext(context: Context, theme: AutoMediaTheme): Context {
    val mode = when (theme) {
        AutoMediaTheme.SYSTEM -> return context
        AutoMediaTheme.LIGHT -> Configuration.UI_MODE_NIGHT_NO
        AutoMediaTheme.DARK -> Configuration.UI_MODE_NIGHT_YES
    }
    return context.createConfigurationContext(Configuration(context.resources.configuration).apply {
        uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or mode
    })
}

/** Keep the value and trend first, even on dashboards that omit the cover or truncate the title. */
internal fun autoMediaMetadata(context: Context, ui: GlucoseWidgetUi, nowMs: Long): MediaMetadata {
    val title = if (ui.status == WidgetReadingStatus.CURRENT) {
        listOfNotNull(
            "${ui.value} ${ui.unit}",
            LiveUpdateFormatter.trendSymbol(ui.trend),
            ui.delta?.let { "· Δ ${context.getString(R.string.widget_delta_per_minute, it)}" },
        ).joinToString(" ")
    } else context.getString(statusLabel(ui.status))
    val subtitle = when {
        ui.status == WidgetReadingStatus.WARMUP -> supportingText(context, ui)
        ui.measuredAtMs != null -> {
            val minutes = (nowMs - ui.measuredAtMs).coerceAtLeast(0L) / MINUTE_MS
            val age = when {
                minutes == 0L -> "<1 min"
                minutes < 60L -> context.getString(R.string.age_minutes, minutes)
                else -> context.getString(R.string.age_hours, minutes / 60L)
            }
            val time = DateFormat.getTimeFormat(context).format(Date(ui.measuredAtMs))
            "$age · $time"
        }
        else -> null
    } ?: context.getString(R.string.app_name)

    // One small in-memory image for the projected Android Auto client. No exported image
    // provider, files containing readings, or duplicated bitmap keys in the Binder transaction.
    return MediaMetadata.Builder()
        .putString(MediaMetadata.METADATA_KEY_MEDIA_ID, GLUCOSE_MEDIA_ID)
        .putString(MediaMetadata.METADATA_KEY_TITLE, title)
        .putString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE, title)
        .putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle)
        .putString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE, subtitle)
        .apply {
            try {
                putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, autoMediaArtwork(context, ui))
            } catch (error: RuntimeException) {
                // A missing font or drawable must not leave the previous reading on screen.
                BleLog.log("android-auto: media artwork failed: ${error.javaClass.simpleName}")
            }
        }
        .build()
}
