package re.abbot.librecr.app.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.drawable.Drawable
import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.ContextCompat
import androidx.core.graphics.withScale
import androidx.glance.unit.ColorProvider
import re.abbot.librecr.protocol.TrendArrowShape
import kotlin.math.roundToInt

/** Shared canvas badge. Only the always-on display forces a night palette. */
internal class WidgetBadgePainter(private val context: Context, private val palette: Context = context) {
    private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val drawables = HashMap<Int, Drawable>()

    fun drawBadge(canvas: Canvas, ui: GlucoseWidgetUi, bounds: RectF) {
        val style = badgeStyle(ui)
        drawTinted(canvas, style.shape, bounds, color(style.container))
        val content = color(style.content)
        val icon = style.icon
        if (icon == null) {
            drawArrow(canvas, ui.trend, bounds, content)
        } else {
            val size = bounds.width() * 0.46f
            val iconBounds = RectF(bounds.centerX() - size / 2f, bounds.centerY() - size / 2f,
                bounds.centerX() + size / 2f, bounds.centerY() + size / 2f)
            drawTinted(canvas, icon, iconBounds, content)
        }
    }

    /** The shared [TrendArrowShape] glyph at 60 % of the badge, as on the widget. */
    private fun drawArrow(canvas: Canvas, trend: String?, badge: RectF, color: Int) {
        val rotation = TrendArrowShape.rotationDegrees(trend) ?: return
        val size = badge.width() * 0.6f
        val left = badge.centerX() - size / 2f
        val top = badge.centerY() - size / 2f
        arrowPaint.color = color
        arrowPaint.strokeWidth = size * TrendArrowShape.STROKE_FRACTION
        canvas.withScale(TrendArrowShape.SCALE, TrendArrowShape.SCALE, badge.centerX(), badge.centerY()) {
            rotate(rotation, badge.centerX(), badge.centerY())
            TrendArrowShape.SEGMENTS.forEach { s ->
                drawLine(left + s.x0 * size, top + s.y0 * size, left + s.x1 * size, top + s.y1 * size, arrowPaint)
            }
        }
    }

    fun drawTinted(canvas: Canvas, @DrawableRes id: Int, bounds: RectF, color: Int) {
        val drawable = drawables.getOrPut(id) { requireNotNull(ContextCompat.getDrawable(context, id)).mutate() }
        drawable.setBounds(bounds.left.roundToInt(), bounds.top.roundToInt(), bounds.right.roundToInt(), bounds.bottom.roundToInt())
        drawable.setTint(color)
        drawable.draw(canvas)
    }

    private fun color(provider: ColorProvider): Int = provider.getColor(palette).toArgb()
}
