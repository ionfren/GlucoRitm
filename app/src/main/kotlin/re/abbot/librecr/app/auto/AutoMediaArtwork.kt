package re.abbot.librecr.app.auto

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.glance.unit.ColorProvider
import re.abbot.librecr.app.R
import re.abbot.librecr.app.widget.GlucoseWidgetUi
import re.abbot.librecr.app.widget.WidgetBadgePainter
import re.abbot.librecr.app.widget.WidgetChartBand
import re.abbot.librecr.app.widget.WidgetColors
import re.abbot.librecr.app.widget.WidgetFonts
import re.abbot.librecr.app.widget.WidgetGlucoseRange
import re.abbot.librecr.app.widget.WidgetReadingStatus
import re.abbot.librecr.app.widget.drawWidgetChart
import re.abbot.librecr.app.widget.statusLabel
import re.abbot.librecr.app.widget.supportingText
import re.abbot.librecr.app.widget.tone
import re.abbot.librecr.app.widget.widgetChartGeometry

/** Album art is a fixed pixel square. Resolve widget colors against the supplied day/night context. */
internal fun autoMediaArtwork(context: Context, ui: GlucoseWidgetUi): Bitmap {
    val bitmap = createBitmap(384, 384)
    val canvas = Canvas(bitmap)
    fun ColorProvider.argb() = getColor(context).toArgb()
    canvas.drawColor(WidgetColors.surface.argb())
    val badges = WidgetBadgePainter(context)
    val bold = ResourcesCompat.getFont(context, R.font.google_sans_rounded_bold) ?: Typeface.DEFAULT_BOLD
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = WidgetFonts.displayTypeface(Typeface.BOLD, bold)
        textAlign = Paint.Align.CENTER
    }

    fun fit(text: String, size: Float, width: Float): Float {
        paint.textSize = size
        val measured = paint.measureText(text)
        if (measured > width) paint.textSize *= width / measured
        return minOf(measured, width)
    }

    fun centered(text: String, x: Float, y: Float, color: Int) {
        // Use the glyphs' visible height so the digits line up with the center of the arrow.
        val bounds = Rect()
        paint.getTextBounds(text, 0, text.length, bounds)
        paint.color = color
        canvas.drawText(text, x, y - bounds.exactCenterY(), paint)
    }

    fun details(y: Float) {
        val line = supportingText(context, ui) ?: return
        paint.typeface = WidgetFonts.labelTypeface(bold)
        fit(line, 40f, 340f)
        centered(line, 192f, y, WidgetColors.onSurfaceVariant.argb())
    }

    if (ui.status != WidgetReadingStatus.CURRENT) {
        // A chart can still contain history when the latest reading is no longer usable.
        val warming = ui.warmupRemainingMinutes != null
        val top = if (warming) 42f else 68f
        badges.drawBadge(canvas, ui, RectF(112f, top, 272f, top + 160f))
        val label = context.getString(statusLabel(ui.status))
        fit(label, 54f, 344f)
        centered(label, 192f, top + 218f, WidgetColors.onSurface.argb())
        if (warming) details(324f)
        return bitmap
    }

    val chart = widgetChartGeometry(ui.chart.points, ui.chart.startMs, ui.chart.endMs, ui.targetLow, ui.targetHigh)
    val centerY = if (chart == null) 145f else 91f
    val valueWidth = fit(ui.value, 152f, 224f)
    val badgeSize = 108f
    val gap = 12f
    val left = (384f - valueWidth - gap - badgeSize) / 2f
    centered(ui.value, left + valueWidth / 2f, centerY, (ui.range?.tone?.accent ?: WidgetColors.onSurface).argb())
    val badgeLeft = left + valueWidth + gap
    val badgeTop = centerY - badgeSize / 2f
    badges.drawBadge(canvas, ui, RectF(badgeLeft, badgeTop, badgeLeft + badgeSize, badgeTop + badgeSize))
    details(centerY + 96f)

    if (chart != null) {
        paint.color = WidgetColors.tile.argb()
        canvas.drawRoundRect(20f, 232f, 364f, 364f, 32f, 32f, paint)
        val below = WidgetGlucoseRange.LOW.tone.accent.argb()
        val inRange = WidgetGlucoseRange.IN_RANGE.tone.accent.argb()
        val above = WidgetGlucoseRange.HIGH.tone.accent.argb()
        drawWidgetChart(canvas, RectF(34f, 238f, 350f, 358f), chart, ui.targetLow, ui.targetHigh, 2f) { band ->
            when (band) {
                WidgetChartBand.BELOW -> below
                WidgetChartBand.IN_RANGE -> inRange
                WidgetChartBand.ABOVE -> above
            }
        }
    }
    return bitmap
}
