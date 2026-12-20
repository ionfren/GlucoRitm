package re.abbot.librecr.app.auto

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.text.format.DateFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import re.abbot.librecr.app.R
import re.abbot.librecr.app.data.AutoMediaTheme
import re.abbot.librecr.app.data.GlucoseUnit
import re.abbot.librecr.app.data.SensorStateStore
import re.abbot.librecr.app.stats.GlucoseSample
import re.abbot.librecr.app.widget.GlucoseWidgetInput
import re.abbot.librecr.app.widget.GlucoseWidgetModel
import re.abbot.librecr.app.widget.glucoseWidgetUi
import re.abbot.librecr.app.widget.previewGlucoseWidgetUi
import java.io.File
import java.util.Date

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AutoMediaContentTest {
    private val app: Context get() = RuntimeEnvironment.getApplication()
    private val at = 1_800_000_000_000L
    private val reading = SensorStateStore.LastGlucose(42, 126, "FALLING", at, -1.8)
    private val model = GlucoseWidgetModel(
        GlucoseWidgetInput(reading),
        history = (30 downTo 1).map { GlucoseSample(126 + it, at - it * 60_000L) },
    )

    private val MediaMetadata.art: Bitmap
        get() = requireNotNull(getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART))

    @Test fun `both title fields carry the selected unit trend and converted rate`() {
        val now = at + 125_000L
        val time = DateFormat.getTimeFormat(app).format(Date(at))
        val subtitle = "${app.getString(R.string.age_minutes, 2)} · $time"
        for ((unit, expected) in listOf(
            GlucoseUnit.MG_DL to "126 mg/dL ↘ · Δ -1.8/min",
            GlucoseUnit.MMOL_L to "7.0 mmol/L ↘ · Δ -0.1/min",
        )) {
            val ui = glucoseWidgetUi(model.copy(unit = unit), now)
            val data = autoMediaMetadata(app, ui, now)
            assertEquals(GLUCOSE_MEDIA_ID, data.getString(MediaMetadata.METADATA_KEY_MEDIA_ID))
            assertEquals(expected, data.getString(MediaMetadata.METADATA_KEY_TITLE))
            assertEquals(expected, data.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE))
            assertEquals(subtitle, data.getString(MediaMetadata.METADATA_KEY_ARTIST))
            assertEquals(subtitle, data.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE))
            assertEquals(384, data.art.width)
            assertEquals(384, data.art.height)
        }
    }

    @Test fun `missing trend and delta do not produce a guessed arrow or rate`() {
        val input = GlucoseWidgetInput(reading.copy(trend = "UNKNOWN", deltaMgDlPerMin = null))
        val data = autoMediaMetadata(app, glucoseWidgetUi(model.copy(input = input), at), at)
        assertEquals("126 mg/dL", data.getString(MediaMetadata.METADATA_KEY_TITLE))
    }

    @Test fun `sensor states replace even a fresh value and warmup shows remaining time`() {
        val cases = listOf(
            GlucoseWidgetInput() to R.string.widget_no_reading,
            GlucoseWidgetInput(reading, unavailableAtMs = at) to R.string.widget_no_reading,
            GlucoseWidgetInput(reading, sensorError = true) to R.string.sensor_error,
            GlucoseWidgetInput(warmupStartedAtMs = at - 900_000L, warmupDurationMinutes = 60) to R.string.sensor_warming_up,
        )
        for ((input, label) in cases) {
            val ui = glucoseWidgetUi(model.copy(input = input), at)
            val data = autoMediaMetadata(app, ui, at)
            assertEquals(app.getString(label), data.getString(MediaMetadata.METADATA_KEY_TITLE))
            assertEquals(app.getString(label), data.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE))
            if (label == R.string.sensor_warming_up) {
                assertEquals(app.getString(R.string.widget_warmup_remaining, 45),
                    data.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE))
            }
        }
    }

    @Test fun `at exactly six minutes old values and history disappear from the cover`() {
        val expires = at + 360_000L
        val fresh = glucoseWidgetUi(model, expires - 1)
        val stale = glucoseWidgetUi(model, expires)
        val other = model.copy(
            input = GlucoseWidgetInput(reading.copy(mgDL = 248, trend = "RISING", deltaMgDlPerMin = 2.0)),
            history = emptyList(),
        )
        val otherStale = glucoseWidgetUi(other, expires)
        assertNotEquals(stale.chart.points, otherStale.chart.points)
        for (theme in listOf(AutoMediaTheme.LIGHT, AutoMediaTheme.DARK)) {
            val context = autoMediaContext(app, theme)
            val before = autoMediaMetadata(context, fresh, expires - 1)
            val after = autoMediaMetadata(context, stale, expires)
            assertEquals("126 mg/dL ↘ · Δ -1.8/min", before.getString(MediaMetadata.METADATA_KEY_TITLE))
            assertEquals(context.getString(R.string.widget_stale), after.getString(MediaMetadata.METADATA_KEY_TITLE))
            assertFalse(before.art.sameAs(after.art))
            assertTrue(after.art.sameAs(autoMediaArtwork(context, otherStale)))
        }
    }

    @Test fun `system and explicit themes resolve the widget surface and range palette`() {
        val ui = glucoseWidgetUi(model, at)
        val light = autoMediaContext(app, AutoMediaTheme.LIGHT)
        val dark = autoMediaContext(light, AutoMediaTheme.DARK)
        assertNotEquals(light.getColor(R.color.glucose_widget_in_range), dark.getColor(R.color.glucose_widget_in_range))
        for (context in listOf(light, dark)) {
            val cover = autoMediaArtwork(autoMediaContext(context, AutoMediaTheme.SYSTEM), ui)
            assertEquals(context.getColor(R.color.glucose_widget_surface), cover.getPixel(0, 0))
            val accent = context.getColor(R.color.glucose_widget_in_range)
            val top = IntArray(cover.width * cover.height / 2)
            cover.getPixels(top, 0, cover.width, 0, 0, cover.width, cover.height / 2)
            assertTrue("The large digits should use the current range color", top.count { it == accent } > 100)
            val withoutHistory = glucoseWidgetUi(model.copy(history = emptyList()), at)
            assertFalse(cover.sameAs(autoMediaArtwork(context, withoutHistory)))
        }
    }

    @Test fun `settings previews use sample values in the selected unit and palette`() {
        val directory = File("build/reports/auto-media-preview").apply { mkdirs() }
        for (unit in GlucoseUnit.entries) {
            val ui = previewGlucoseWidgetUi(at, unit)
            assertEquals(unit.format(112), ui.value)
            assertEquals(unit.label, ui.unit)
            assertEquals(if (unit == GlucoseUnit.MG_DL) "+1.1" else "+0.1", ui.delta)
            for (theme in listOf(AutoMediaTheme.LIGHT, AutoMediaTheme.DARK)) {
                val bitmap = autoMediaArtwork(autoMediaContext(app, theme), ui)
                File(directory, "${theme.name}-${unit.name}.png").outputStream().use {
                    assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                }
            }
        }
    }
}
