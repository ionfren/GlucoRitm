package re.abbot.librecr.app.live

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import re.abbot.librecr.protocol.TrendArrowShape

/** White on transparent, as required by OngoingActivity, including ambient mode. */
internal object WearLiveUpdateIcon {
    fun create(
        content: WearLiveUpdateContent,
        fields: Set<WearLiveUpdateField> = WearLiveUpdateField.ALL,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)
        }
        val rotation = if (WearLiveUpdateField.TREND in fields) {
            TrendArrowShape.rotationDegrees(content.reading?.trend)
        } else null
        if (fields != WearLiveUpdateField.ALL) {
            // At most three rows. Use the sample's clock time since a bitmap cannot tick.
            val rows = buildList {
                val showDelta = WearLiveUpdateField.DELTA in fields
                if (WearLiveUpdateField.GLUCOSE in fields || (showDelta && content.reading == null)) {
                    add(content.value)
                }
                if (showDelta && content.reading != null) add(content.delta)
                if (WearLiveUpdateField.AGE in fields && content.hasFreshObservation) add(content.observationTime())
                if (isEmpty() && rotation == null) add("--")
            }
            val height = 96f / (rows.size + if (rotation != null) 1 else 0)
            if (rotation != null) drawArrow(canvas, paint, rotation, height)
            val bounds = Rect()
            var center = if (rotation != null) height * 1.5f else height * 0.5f
            for (text in rows) {
                paint.fitWidth(text, height)
                paint.getTextBounds(text, 0, text.length, bounds)
                canvas.drawText(text, 48f, center - bounds.exactCenterY(), paint)
                center += height
            }
            return bitmap
        }
        if (rotation != null) drawArrow(canvas, paint, rotation, 26f)
        val value = content.value
        paint.fitWidth(value, 42f)
        canvas.drawText(value, 48f, 64f, paint)
        val secondary = when {
            content.reading != null -> "${content.delta} ${content.observationTime()}"
            content.hasFreshObservation -> content.observationTime()
            else -> content.delta
        }
        paint.fitWidth(secondary, 23f)
        canvas.drawText(secondary, 48f, 91f, paint)
        return bitmap
    }

    private fun drawArrow(canvas: Canvas, paint: Paint, rotation: Float, size: Float) {
        canvas.save()
        canvas.translate(48f - size / 2f, 0f)
        canvas.scale(size, size)
        canvas.scale(TrendArrowShape.SCALE, TrendArrowShape.SCALE, 0.5f, 0.5f)
        canvas.rotate(rotation, 0.5f, 0.5f)
        paint.strokeWidth = TrendArrowShape.STROKE_FRACTION
        paint.strokeCap = Paint.Cap.ROUND
        TrendArrowShape.SEGMENTS.forEach {
            canvas.drawLine(it.x0, it.y0, it.x1, it.y1, paint)
        }
        canvas.restore()
    }

    private fun Paint.fitWidth(text: String, size: Float) {
        textSize = size
        val width = measureText(text)
        if (width > 90f) textSize *= 90f / width
    }
}
